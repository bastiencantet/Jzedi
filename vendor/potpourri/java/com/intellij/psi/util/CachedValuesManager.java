package com.intellij.psi.util;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import java.util.concurrent.ConcurrentHashMap;

public final class CachedValuesManager {
    private final ConcurrentHashMap<Class<?>, Key<?>> providerKeys = new ConcurrentHashMap<>();

    public static CachedValuesManager getManager(Project project) {
        return project.getService(CachedValuesManager.class);
    }

    public <T> CachedValue<T> createCachedValue(CachedValueProvider<T> provider) {
        return createCachedValue(provider, false);
    }

    public <T> CachedValue<T> createCachedValue(CachedValueProvider<T> provider, boolean trackValue) {
        return new Entry<>(provider, trackValue);
    }

    public <T> T getCachedValue(UserDataHolder holder, CachedValueProvider<T> provider) {
        @SuppressWarnings("unchecked")
        var key = (Key<CachedValue<T>>) providerKeys.computeIfAbsent(provider.getClass(),
                type -> Key.create(type.getName()));
        return getCachedValue(holder, key, provider, false);
    }

    public <T> T getCachedValue(UserDataHolder holder, Key<CachedValue<T>> key,
                               CachedValueProvider<T> provider, boolean trackValue) {
        CachedValue<T> value;
        synchronized (holder) {
            value = holder.getUserData(key);
            if (value == null) {
                value = createCachedValue(provider, trackValue);
                holder.putUserData(key, value);
            }
        }
        return value.getValue();
    }

    public static <T> T getCachedValue(PsiElement element, CachedValueProvider<T> provider) {
        if (element.getProject() != null) {
            return getManager(element.getProject()).getCachedValue((UserDataHolder) element, provider);
        }
        return createResult(provider);
    }

    private static <T> T createResult(CachedValueProvider<T> provider) {
        var result = provider.compute();
        return result == null ? null : result.getValue();
    }

    private static Long stamp(Object dependency) {
        if (dependency instanceof ModificationTracker tracker) return tracker.getModificationCount();
        if (dependency instanceof PsiElement element) {
            var file = element.isValid() ? element.getContainingFile() : null;
            dependency = file == null ? null : file.getVirtualFile();
        }
        if (dependency instanceof VirtualFile file && file.isValid()) {
            long stamp = file.getModificationStamp();
            return stamp == -1 ? null : stamp;
        }
        return null;
    }

    private static final class Entry<T> implements CachedValue<T> {
        private final CachedValueProvider<T> provider;
        private final boolean trackValue;
        private CachedValueProvider.Result<T> previous;
        private Object[] dependencies;
        private Long[] stamps;
        private Long valueStamp;

        Entry(CachedValueProvider<T> provider, boolean trackValue) {
            this.provider = provider;
            this.trackValue = trackValue;
        }

        @Override public CachedValueProvider<T> getValueProvider() { return provider; }

        @Override public synchronized boolean hasUpToDateValue() {
            if (previous == null || stamps == null) return false;
            for (int i = 0; i < stamps.length; i++) {
                if (stamps[i] == null || !stamps[i].equals(stamp(dependencies[i]))) return false;
            }
            return !trackValue || previous.getValue() == null
                    || (valueStamp != null && valueStamp.equals(stamp(previous.getValue())));
        }

        @Override public synchronized T getValue() {
            if (hasUpToDateValue()) return previous.getValue();
            previous = null;
            dependencies = null;
            stamps = null;
            valueStamp = null;
            var result = provider.compute();
            if (result == null) return null;
            dependencies = result.getDependencyItems();
            stamps = new Long[dependencies.length];
            for (int i = 0; i < dependencies.length; i++) stamps[i] = stamp(dependencies[i]);
            if (trackValue) valueStamp = stamp(result.getValue());
            previous = result;
            return result.getValue();
        }
    }
}
