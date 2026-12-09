package com.intellij.openapi.actionSystem;

import com.intellij.openapi.actionSystem.ex.ActionManagerEx;
import java.util.LinkedHashMap;
import java.util.Map;
import com.intellij.openapi.extensions.PluginId;

/** The action worker only registers actions instantiated in this process. */
public abstract class ActionManager {
    private final Map<String, AnAction> actions = new LinkedHashMap<>();
    private final Map<String, PluginId> owners = new LinkedHashMap<>();
    public synchronized void registerAction(String id, AnAction action, PluginId plugin) {
        registerAction(id, action);
        owners.put(id, plugin);
    }
    public synchronized String[] getPluginActions(PluginId plugin) {
        return owners.entrySet().stream().filter(e -> e.getValue() == plugin).map(Map.Entry::getKey).toArray(String[]::new);
    }
    public ActionToolbar createActionToolbar(String place, ActionGroup group, boolean horizontal) {
        return new SwingActionToolbar(place, group, horizontal);
    }
    public static ActionManager getInstance() { return ActionManagerEx.getInstanceEx(); }
    public synchronized void registerAction(String id, AnAction action) {
        if (actions.putIfAbsent(id, action) != null) throw new IllegalArgumentException("Duplicate action: " + id);
    }
    public synchronized AnAction getAction(String id) { return actions.get(id); }
    public synchronized String getId(AnAction action) {
        for (var entry : actions.entrySet()) if (entry.getValue() == action) return entry.getKey();
        return null;
    }
    public synchronized void unregisterAction(String id) { actions.remove(id); owners.remove(id); }
}
