package com.intellij.openapi.actionSystem;

import com.intellij.openapi.actionSystem.ex.ActionManagerEx;
import java.util.LinkedHashMap;
import java.util.Map;
import com.intellij.openapi.extensions.PluginId;

/** Action instances belong to the current worker and plugin loader. */
public abstract class ActionManager {
    private ClassLoader windowLoader;
    private DescriptorActions descriptor;
    public synchronized void attachWindowLoader(ClassLoader loader) {
        if (windowLoader != null && windowLoader != loader) throw new IllegalStateException("Window loader changed");
        windowLoader = loader;
    }
    private void loadDescriptor() {
        if (windowLoader != null && descriptor == null) {
            descriptor = new DescriptorActions(windowLoader);
            descriptor.registerOwners(owners);
        }
    }
    private final Map<String, AnAction> actions = new LinkedHashMap<>();
    protected ActionManager() {
        actions.put("EditorSelectWord", new com.intellij.openapi.editor.actions.SelectWordAction());
        actions.put("Find", new com.intellij.find.editorHeaderActions.ShowSearchHeaderAction(false));
        actions.put("Replace", new com.intellij.find.editorHeaderActions.ShowSearchHeaderAction(true));
        actions.put("FindNext", new com.intellij.find.editorHeaderActions.NextOccurrenceAction());
        actions.put("FindPrevious", new com.intellij.find.editorHeaderActions.PrevOccurrenceAction());
    }
    private final Map<String, PluginId> owners = new LinkedHashMap<>();
    public synchronized void registerAction(String id, AnAction action, PluginId plugin) {
        registerAction(id, action);
        owners.put(id, plugin);
    }
    public synchronized String[] getPluginActions(PluginId plugin) {
        loadDescriptor();
        return owners.entrySet().stream().filter(e -> e.getValue() == plugin).map(Map.Entry::getKey).toArray(String[]::new);
    }
    public ActionToolbar createActionToolbar(String place, ActionGroup group, boolean horizontal) {
        return new com.intellij.openapi.actionSystem.impl.ActionToolbarImpl(place, group, horizontal);
    }
    public ActionPopupMenu createActionPopupMenu(String place, ActionGroup group) {
        return new SwingActionPopupMenu(place, group);
    }
    public static ActionManager getInstance() { return ActionManagerEx.getInstanceEx(); }
    public com.intellij.openapi.util.ActionCallback tryToExecute(AnAction action, java.awt.event.InputEvent input,
                                                                java.awt.Component contextComponent, String place,
                                                                boolean now) {
        var app = com.intellij.openapi.application.ApplicationManager.getApplication();
        if (app.getServiceIfCreated(ActionManagerEx.class) != this)
            return com.intellij.openapi.util.ActionCallback.REJECTED;
        return app.getService(WorkerActionQueue.class).execute(action, input, contextComponent, place, now);
    }

    public synchronized void registerAction(String id, AnAction action) {
        if (actions.putIfAbsent(id, action) != null) throw new IllegalArgumentException("Duplicate action: " + id);
    }
    public synchronized AnAction getAction(String id) {
        AnAction action = actions.get(id);
        if (action != null) return action;
        loadDescriptor();
        if (descriptor == null) return null;
        action = descriptor.resolve(id, this);
        if (action != null) actions.put(id, action);
        return action;
    }
    public synchronized ActionGroup getPlatformActionGroup(String id, String label) {
        var action = getAction(id);
        if (action instanceof ActionGroup group) return group;
        if (action != null || descriptor == null) return null;
        var contributed = descriptor.platformGroup(id, label, this);
        if (contributed != null) actions.put(id, contributed);
        return contributed;
    }

    public static String defaultShortcutProfile() {
        return com.intellij.openapi.util.SystemInfo.isMac ? "Mac OS X 10.5+" : "$default";
    }

    public synchronized String[] getShortcutActionIds() {
        loadDescriptor();
        var ids = new java.util.LinkedHashSet<>(actions.keySet());
        if (descriptor != null) descriptor.collectActionIds(ids);
        return ids.toArray(String[]::new);
    }

    public KeyboardShortcut getKeyboardShortcut(String actionId) {
        for (var shortcut : getActionShortcuts(actionId, defaultShortcutProfile()))
            if (shortcut instanceof KeyboardShortcut key) return key;
        return null;
    }

    public synchronized Shortcut[] getActionShortcuts(String id, String profile) {
        loadDescriptor();
        if (actions.containsKey(id) && defaultShortcutProfile().equals(profile)) return shortcutReference(id, profile);
        return descriptor == null ? shortcutReference(id, profile) : descriptor.shortcuts(id, profile, this);
    }

    synchronized Shortcut[] shortcutReference(String id, String profile) {
        var action = actions.get(id);
        if (action != null) return action.getShortcutSet().getShortcuts();
        // Descriptor actions may inherit this platform binding without invoking a host action.
        if ("Refresh".equals(id)) {
            String stroke = "Mac OS X 10.5+".equals(profile) ? "meta R" : "ctrl F5";
            return new Shortcut[]{new KeyboardShortcut(javax.swing.KeyStroke.getKeyStroke(stroke), null)};
        }
        return new Shortcut[0];
    }

    public synchronized String getId(AnAction action) {
        for (var entry : actions.entrySet()) if (entry.getValue() == action) return entry.getKey();
        return null;
    }
    public synchronized void unregisterAction(String id) {
        loadDescriptor();
        if (descriptor != null) descriptor.remove(id);
        actions.remove(id);
        owners.remove(id);
    }
}
