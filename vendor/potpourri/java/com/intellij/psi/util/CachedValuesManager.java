package com.intellij.psi.util;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Getter;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

public final class CachedValuesManager {
    private static final class ProviderKeys extends ClassValue<Key<?>> {
        @Override protected Key<?> computeValue(Class<?> provider) {
            return Key.create(provider.getName());
        }

        @SuppressWarnings("unchecked")
        <T> Key<CachedValue<T>> key(Class<?> provider) {
            return (Key<CachedValue<T>>) get(provider);
        }
    }

    private final ProviderKeys providerKeys = new ProviderKeys();
    private final ProviderKeys psiKeys = new ProviderKeys();
    private final ProviderKeys projectPsiKeys = new ProviderKeys();

    public static CachedValuesManager getManager(Project project) {
        return project.getService(CachedValuesManager.class);
    }

    public <T> CachedValue<T> createCachedValue(CachedValueProvider<T> provider) {
        return createCachedValue(provider, false);
    }

    public <T> CachedValue<T> createCachedValue(CachedValueProvider<T> provider, boolean trackValue) {
        return new Entry<>(provider, trackValue);
    }

    public <T> CachedValue<T> createCachedValue(UserDataHolder holder,
                                                CachedValueProvider<T> provider, boolean trackValue) {
        Objects.requireNonNull(holder);
        return createCachedValue(provider, trackValue);
    }

    public <T> Key<CachedValue<T>> getKeyForClass(Class<?> provider) {
        return providerKeys.key(provider);
    }

    public <T, P> ParameterizedCachedValue<T, P> createParameterizedCachedValue(
            ParameterizedCachedValueProvider<T, P> provider, boolean trackValue) {
        return new ParameterizedEntry<>(provider, trackValue);
    }

    protected <T, P> ParameterizedCachedValue<T, P> createParameterizedCachedValue(
            UserDataHolder holder, ParameterizedCachedValueProvider<T, P> provider, boolean trackValue) {
        Objects.requireNonNull(holder);
        return createParameterizedCachedValue(provider, trackValue);
    }

    public <T, P> T getParameterizedCachedValue(UserDataHolder holder, Key<ParameterizedCachedValue<T, P>> key,
            ParameterizedCachedValueProvider<T, P> provider, boolean trackValue, P parameter) {
        return entry(holder, key, () -> createParameterizedCachedValue(holder, provider, trackValue))
                .getValue(parameter);
    }

    public <T> T getCachedValue(UserDataHolder holder, CachedValueProvider<T> provider) {
        return getCachedValue(holder, getKeyForClass(provider.getClass()), provider, false);
    }

    public <T> T getCachedValue(UserDataHolder holder, Key<CachedValue<T>> key,
                               CachedValueProvider<T> provider, boolean trackValue) {
        return entry(holder, key, () -> createCachedValue(holder, provider, trackValue)).getValue();
    }

    private static <V> V entry(UserDataHolder holder, Key<V> key, Supplier<V> create) {
        synchronized (holder) {
            V value = holder.getUserData(key);
            if (value == null) {
                value = create.get();
                holder.putUserData(key, value);
            }
            return value;
        }
    }

    public static <T> T getCachedValue(PsiElement element, CachedValueProvider<T> provider) {
        var project = element.getProject();
        if (project == null || project.isDisposed() || !element.isValid()) return createResult(provider);
        return getCachedValue(element, getManager(project).psiKeys.key(provider.getClass()), provider);
    }

    public static <E extends PsiElement, T> T getProjectPsiDependentCache(E element,
            Function<? super E, ? extends T> compute) {
        var project = element.getProject();
        if (project == null || project.isDisposed() || !element.isValid()) return compute.apply(element);
        Key<CachedValue<T>> key = getManager(project).projectPsiKeys.key(compute.getClass());
        return getCachedValue(element, key, () -> CachedValueProvider.Result.createSingleDependency(
                compute.apply(element), com.intellij.psi.PsiManager.getInstance(project).getModificationTracker()));
    }

    public static <T> T getCachedValue(PsiElement element, Key<CachedValue<T>> key,
                                       CachedValueProvider<T> provider) {
        Objects.requireNonNull(element);
        Objects.requireNonNull(key);
        Objects.requireNonNull(provider);
        var project = element.getProject();
        if (project == null || project.isDisposed() || !element.isValid()) return createResult(provider);
        return getManager(project).getCachedValue(element, key, () -> {
            var result = provider.compute();
            if (result == null || element.isPhysical()) return result;
            var file = element.getContainingFile();
            if (file == null) return result;
            var dependencies = result.getDependencyItems();
            for (var dependency : dependencies) {
                if (dependency == file) return result;
            }
            var withFile = Arrays.copyOf(dependencies, dependencies.length + 1);
            withFile[dependencies.length] = file;
            return CachedValueProvider.Result.create(result.getValue(), withFile);
        }, false);
    }

    private static <T> T createResult(CachedValueProvider<T> provider) {
        var result = provider.compute();
        return result == null ? null : result.getValue();
    }

    private record PsiStamp(long modification, Long backingFile) {}

    private static Long fileStamp(VirtualFile file) {
        if (!file.isValid()) return null;
        long stamp = file.getModificationStamp();
        return stamp == -1 ? null : stamp;
    }

    private static Object stamp(Object dependency) {
        if (dependency instanceof ModificationTracker tracker) return tracker.getModificationCount();
        if (dependency instanceof PsiElement element) {
            var file = element.isValid() ? element.getContainingFile() : null;
            if (file == null || !file.isValid()) return null;
            long modification = file.getModificationStamp();
            if (modification == -1) return null;
            var backing = file.getVirtualFile();
            Long backingStamp = backing == null ? null : fileStamp(backing);
            return backing == null || backingStamp != null ? new PsiStamp(modification, backingStamp) : null;
        }
        return dependency instanceof VirtualFile file ? fileStamp(file) : null;
    }

    private static final class Entry<T> extends State<T, Void> implements CachedValue<T> {
        private final CachedValueProvider<T> provider;

        Entry(CachedValueProvider<T> provider, boolean trackValue) {
            super(trackValue);
            this.provider = Objects.requireNonNull(provider);
        }

        @Override public CachedValueProvider<T> getValueProvider() { return provider; }
        @Override public T getValue() { return read(null); }
        @Override CachedValueProvider.Result<T> compute(Void unused) { return provider.compute(); }
    }

    private static final class ParameterizedEntry<T, P> extends State<T, P>
            implements ParameterizedCachedValue<T, P> {
        private final ParameterizedCachedValueProvider<T, P> provider;

        ParameterizedEntry(ParameterizedCachedValueProvider<T, P> provider, boolean trackValue) {
            super(trackValue);
            this.provider = Objects.requireNonNull(provider);
        }

        @Override public ParameterizedCachedValueProvider<T, P> getValueProvider() { return provider; }
        @Override public T getValue(P parameter) { return read(parameter); }
        @Override CachedValueProvider.Result<T> compute(P parameter) { return provider.compute(parameter); }
    }

    private abstract static class State<T, P> {
        private final boolean trackValue;
        private CachedValueProvider.Result<T> previous;
        private Object[] dependencies;
        private Object[] stamps;
        private Object valueStamp;

        State(boolean trackValue) {
            this.trackValue = trackValue;
        }

        abstract CachedValueProvider.Result<T> compute(P parameter);

        public synchronized Getter<T> getUpToDateOrNull() {
            if (!hasUpToDateValue()) return null;
            T value = previous.getValue();
            return () -> value;
        }

        public synchronized boolean hasUpToDateValue() {
            if (previous == null || stamps == null) return false;
            for (int i = 0; i < stamps.length; i++) {
                if (stamps[i] == null || !stamps[i].equals(stamp(dependencies[i]))) return false;
            }
            return !trackValue || previous.getValue() == null
                    || (valueStamp != null && valueStamp.equals(stamp(previous.getValue())));
        }

        synchronized T read(P parameter) {
            if (hasUpToDateValue()) return previous.getValue();
            previous = null;
            dependencies = null;
            stamps = null;
            valueStamp = null;
            var result = compute(parameter);
            // A missing result has no dependencies. A result holding null can still depend on a file.
            if (result == null) result = CachedValueProvider.Result.create(null);
            dependencies = result.getDependencyItems();
            stamps = new Object[dependencies.length];
            for (int i = 0; i < dependencies.length; i++) stamps[i] = stamp(dependencies[i]);
            if (trackValue) valueStamp = stamp(result.getValue());
            previous = result;
            return result.getValue();
        }
    }
}
