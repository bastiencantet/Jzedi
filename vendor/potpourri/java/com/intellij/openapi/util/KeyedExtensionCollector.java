package com.intellij.openapi.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.util.KeyedLazyInstance;
import java.util.*;
import java.util.function.Predicate;

public class KeyedExtensionCollector<T,K> implements ModificationTracker {
    private final String name;
    private final ExtensionPointName<? extends KeyedLazyInstance<T>> point;
    public KeyedExtensionCollector(ExtensionPointName<? extends KeyedLazyInstance<T>> point) {
        this.name = point.getName();
        this.point = point;
    }
    public KeyedExtensionCollector(String name) { this(ExtensionPointName.<KeyedLazyInstance<T>>create(name)); }
    public String getName() { return name; }
    protected String keyToString(K key) { return key.toString(); }

    public static final class Registry {
        private final Map<Object,Map<String,List<Object>>> values = new IdentityHashMap<>();
        private long changes;
        synchronized void add(Object owner, String key, Object value) {
            values.computeIfAbsent(owner, ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
            changes++;
        }
        synchronized void remove(Object owner, String key, Object value) {
            var map = values.get(owner);
            if (map == null) return;
            var list = map.get(key);
            if (list == null || !list.remove(value)) return;
            if (list.isEmpty()) map.remove(key);
            if (map.isEmpty()) values.remove(owner);
            changes++;
        }
    }

    private Registry registry() { return ApplicationManager.getApplication().getService(Registry.class); }
    public void addExplicitExtension(K key, T extension) { registry().add(this, keyToString(key), Objects.requireNonNull(extension)); }
    public void addExplicitExtension(K key, T extension, Disposable parent) {
        var scope = registry();
        String id = keyToString(key);
        scope.add(this, id, Objects.requireNonNull(extension));
        Disposer.register(parent, () -> scope.remove(this, id, extension));
    }
    public void removeExplicitExtension(K key, T extension) { registry().remove(this, keyToString(key), extension); }
    public void clearCache() { var scope = registry(); synchronized (scope) { scope.changes++; } }
    protected void invalidateCacheForExtension(String key) { clearCache(); }
    @Override public long getModificationCount() { var scope = registry(); synchronized (scope) { return scope.changes; } }
    public final List<T> forKey(K key) { return List.copyOf(buildExtensions(keyToString(key), key)); }
    public final T findSingle(K key) { var values = forKey(key); return values.isEmpty() ? null : values.get(0); }
    protected List<T> buildExtensions(String id, K key) { return buildExtensions(Set.of(id)); }
    protected final List<KeyedLazyInstance<T>> getExtensions() { return List.copyOf(point.getExtensionList()); }
    public static <T> T instantiate(KeyedLazyInstance<T> item) { return item.getInstance(); }
    @SuppressWarnings("unchecked")
    protected final List<T> buildExtensionsFromExplicitRegistration(Predicate<? super String> filter) {
        var result = new ArrayList<T>();
        var scope = registry();
        synchronized (scope) {
            scope.values.getOrDefault(this, Map.of()).forEach((key, items) -> {
                if (filter.test(key)) for (Object value : items) result.add((T) value);
            });
        }
        return result;
    }
    @SuppressWarnings("unchecked")
    protected final List<T> buildExtensions(Set<String> ids) {
        var result = new ArrayList<T>();
        var app = (ApplicationManager) ApplicationManager.getApplication();
        for (String id : ids) {
            result.addAll(buildExtensionsFromExplicitRegistration(id::equals));
            for (var entry : getExtensions()) if (id.equals(entry.getKey())) result.add(instantiate(entry));
            for (String impl : app.declaredImplementations("@" + name + ":" + id + ":")) {
                try { result.add((T) app.getService(Class.forName(impl, false, potpourri.WindowPool.pluginCallerLoader()))); }
                catch (ClassNotFoundException failure) { throw new IllegalStateException(impl, failure); }
            }
        }
        return result;
    }
    public boolean hasAnyExtensions() {
        var app = (ApplicationManager) ApplicationManager.getApplication();
        return !getExtensions().isEmpty() || !buildExtensionsFromExplicitRegistration(key -> true).isEmpty()
                || !app.declaredImplementations("@" + name + ":").isEmpty();
    }
}
