package com.intellij.openapi.extensions;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;

public final class ExtensionPointName<T> {
    private final String name;
    public ExtensionPointName() { name = null; }
    public ExtensionPointName(String name) { this.name = java.util.Objects.requireNonNull(name); }
    public static final Companion Companion = new Companion();
    private static final WeakHashMap<ClassLoader,java.util.Map<String, ExtensionPointName<?>>> points = new WeakHashMap<>();
    public static final class Companion {
        public <S> ExtensionPointName<S> create(String name) { return ExtensionPointName.create(name); }
    }
    @SuppressWarnings("unchecked")
    public static synchronized <S> ExtensionPointName<S> create(String name) {
        return (ExtensionPointName<S>) points.computeIfAbsent(Thread.currentThread().getContextClassLoader(),
            ignored -> new java.util.HashMap<>()).computeIfAbsent(name, ignored -> new ExtensionPointName<>());
    }
    public static synchronized void declare(ClassLoader loader, String point, String className) {
        points.computeIfAbsent(loader, ignored -> new java.util.HashMap<>())
              .computeIfAbsent(point, ignored -> new ExtensionPointName<>()).pending.add(className);
    }
    private final List<String> pending = new ArrayList<>();
    private final List<T> loaded = new ArrayList<>();
    public static synchronized void release(ClassLoader loader) { points.remove(loader); }
    private final WeakHashMap<ClassLoader,List<WeakReference<T>>> entries = new WeakHashMap<>();
    private ClassLoader loader() { return Thread.currentThread().getContextClassLoader(); }
    public synchronized void register(T entry) {
        if (name != null) {
            ExtensionPointName.<T>create(name).register(entry);
            return;
        }
        entries.computeIfAbsent(loader(), k -> new ArrayList<>()).add(new WeakReference<>(entry));
    }
    public synchronized List<T> getExtensionList() {
        if (name != null) return ExtensionPointName.<T>create(name).getExtensionList();
        while (!pending.isEmpty()) {
            String name = pending.remove(0);
            try {
                var constructor = Class.forName(name, false, loader()).getDeclaredConstructor();
                if (!constructor.canAccess(null) && !constructor.trySetAccessible()) throw new IllegalAccessException(name);
                @SuppressWarnings("unchecked")
                T value = (T) constructor.newInstance();
                loaded.add(value);
                register(value);
            } catch (ReflectiveOperationException | LinkageError error) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Cannot load " + name, error);
            }
        }
        return entries.getOrDefault(loader(), List.of()).stream()
            .map(WeakReference::get).filter(java.util.Objects::nonNull).toList();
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
