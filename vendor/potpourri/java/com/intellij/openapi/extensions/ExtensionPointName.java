package com.intellij.openapi.extensions;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;

public final class ExtensionPointName<T> extends BaseExtensionPointName<T> {
    private final String name;
    private final Class<T> extensionType;
    public ExtensionPointName() { this(null, null, false); }
    public ExtensionPointName(String name) { this(name, null); }
    public ExtensionPointName(String name, Class<T> extensionType) {
        this(java.util.Objects.requireNonNull(name), extensionType, true);
    }
    private ExtensionPointName(String name, Class<T> extensionType, boolean delegate) {
        super(name);
        this.name = delegate ? name : null;
        this.extensionType = extensionType;
    }
    public static final Companion Companion = new Companion();
    private static final WeakHashMap<ClassLoader,java.util.Map<String, ExtensionPointName<?>>> points = new WeakHashMap<>();
    public static final class Companion {
        public <S> ExtensionPointName<S> create(String name) { return ExtensionPointName.create(name); }
    }
    @SuppressWarnings("unchecked")
    public static synchronized <S> ExtensionPointName<S> create(String name) {
        return (ExtensionPointName<S>) points.computeIfAbsent(Thread.currentThread().getContextClassLoader(),
            ignored -> new java.util.HashMap<>()).computeIfAbsent(name, key -> new ExtensionPointName<>(key, null, false));
    }
    public static void declare(ClassLoader loader, String point, String className) {
        ExtensionPointName<?> extension;
        synchronized (ExtensionPointName.class) {
            extension = points.computeIfAbsent(loader, ignored -> new java.util.HashMap<>())
                    .computeIfAbsent(point, key -> new ExtensionPointName<>(key, null, false));
        }
        synchronized (extension) {
            extension.pending.add(className);
        }
        extension.changed(loader);
    }

    private final List<String> pending = new ArrayList<>();
    private final List<T> loaded = new ArrayList<>();
    public static synchronized void release(ClassLoader loader) { points.remove(loader); }
    private final WeakHashMap<ClassLoader,List<WeakReference<T>>> entries = new WeakHashMap<>();
    private final WeakHashMap<ClassLoader,List<Runnable>> listeners = new WeakHashMap<>();
    private ClassLoader loader() { return Thread.currentThread().getContextClassLoader(); }

    public void addChangeListener(kotlinx.coroutines.CoroutineScope scope, Runnable listener) {
        if (name != null) {
            ExtensionPointName.<T>create(name).addChangeListener(scope, listener);
            return;
        }
        ClassLoader owner = loader();
        Runnable registered = listener::run;
        synchronized (this) {
            listeners.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(registered);
        }
        ScopeLifetime.removeOnCompletion(scope, () -> {
            synchronized (this) {
                var current = listeners.get(owner);
                if (current != null) {
                    current.remove(registered);
                    if (current.isEmpty()) listeners.remove(owner);
                }
            }
        });
    }

    private static final class ScopeLifetime {
        static void removeOnCompletion(kotlinx.coroutines.CoroutineScope scope, Runnable remove) {
            var job = (kotlinx.coroutines.Job)scope.getCoroutineContext().get(kotlinx.coroutines.Job.Key);
            if (job == null) {
                remove.run();
                throw new IllegalArgumentException("The listener scope has no Job");
            }
            job.invokeOnCompletion(cause -> {
                remove.run();
                return kotlin.Unit.INSTANCE;
            });
        }
    }

    public void register(T entry) {
        if (name != null) {
            ExtensionPointName.<T>create(name).register(entry);
            return;
        }
        ClassLoader owner = loader();
        synchronized (this) {
            remember(owner, entry);
        }
        changed(owner);
    }

    private void remember(ClassLoader owner, T entry) {
        entries.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(new WeakReference<>(entry));
    }

    private void changed(ClassLoader owner) {
        List<Runnable> callbacks;
        synchronized (this) {
            callbacks = List.copyOf(listeners.getOrDefault(owner, List.of()));
        }
        for (var callback : callbacks) callback.run();
    }

    public synchronized List<T> getExtensionList() {
        if (name != null) return ExtensionPointName.<T>create(name).getExtensionList();
        while (!pending.isEmpty()) {
            String name = pending.remove(0);
            try {
                Class<?> type = Class.forName(name, false, loader());
                @SuppressWarnings("unchecked")
                T value = (T) com.intellij.openapi.application.ApplicationManager.createExtension(type);
                loaded.add(value);
                remember(loader(), value);
            } catch (ReflectiveOperationException | LinkageError error) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Cannot load " + name, error);
            }
        }
        return entries.getOrDefault(loader(), List.of()).stream()
            .map(WeakReference::get).filter(java.util.Objects::nonNull).toList();
    }
    @SuppressWarnings("unchecked")
    public T[] getExtensions() {
        var extensions = getExtensionList();
        return extensionType == null
                ? (T[]) extensions.toArray()
                : extensions.toArray(size -> (T[]) java.lang.reflect.Array.newInstance(extensionType, size));
    }

    public T findFirstSafe(java.util.function.Predicate<? super T> predicate) {
        for (T entry : getExtensionList()) {
            try { if (predicate.test(entry)) return entry; }
            catch (RuntimeException | LinkageError error) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Extension failed", error);
            }
        }
        return null;
    }
    public <S extends T> S findExtension(Class<S> type) {
        for (T entry : getExtensionList()) if (type.isInstance(entry)) return type.cast(entry);
        return null;
    }
}
