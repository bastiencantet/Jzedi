package com.intellij.util.indexing;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.PluginId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

public class ID<K,V> extends IndexId<K,V> {
    private final PluginId plugin;
    private final int number;

    public static final class Registry {
        private int sequence;
        private final LinkedHashMap<String,ID<?,?>> ids = new LinkedHashMap<>();
    }
    private static Registry registry() { return ApplicationManager.getApplication().getService(Registry.class); }
    protected ID(String name, PluginId plugin) {
        this(name, plugin, registry());
    }
    private ID(String name, PluginId plugin, Registry r) {
        super(name);
        this.plugin = plugin;
        synchronized (r) {
            if (r.ids.containsKey(name)) throw new IllegalArgumentException("Duplicate index " + name);
            number = ++r.sequence;
            r.ids.put(name, this);
        }
    }
    @SuppressWarnings("unchecked")
    public static <K,V> ID<K,V> create(String name) {
        Registry r = registry();
        synchronized (r) {
            ID<K,V> existing = (ID<K,V>) r.ids.get(name);
            return existing == null ? new ID<>(name, null, r) : existing;
        }
    }
    @SuppressWarnings("unchecked")
    public static <K,V> ID<K,V> findByName(String name) {
        Registry r = registry();
        synchronized (r) { return (ID<K,V>) r.ids.get(name); }
    }
    public static Collection<ID<?,?>> getRegisteredIds() {
        Registry r = registry();
        synchronized (r) { return List.copyOf(r.ids.values()); }
    }
    public static ID<?,?> findById(int id) {
        for (var item : getRegisteredIds()) if (item.number == id) return item;
        return null;
    }
    public static void unloadId(ID<?,?> id) {
        Registry r = registry();
        synchronized (r) { r.ids.remove(id.getName(), id); }
    }
    public int getUniqueId() { return number; }
    public PluginId getPluginId() { return plugin; }
}
