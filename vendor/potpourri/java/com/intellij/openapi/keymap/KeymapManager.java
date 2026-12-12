package com.intellij.openapi.keymap;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.KeyStroke;

/** View of the bridge worker's shortcuts. Native editor keymaps live outside this worker. */
public abstract class KeymapManager {
    public static final String DEFAULT_IDEA_KEYMAP = "$default";
    public static final String MAC_OS_X_10_5_PLUS_KEYMAP = "Mac OS X 10.5+";

    public static KeymapManager getInstance() {
        return ApplicationManager.getApplication().getService(WorkerKeymaps.class);
    }

    public abstract Keymap getActiveKeymap();
    public abstract Keymap getKeymap(String name);

    private static final class WorkerKeymaps extends KeymapManager {
        private final WeakReference<Application> owner = new WeakReference<>(ApplicationManager.getApplication());
        private final WeakReference<ActionManager> actions = new WeakReference<>(ActionManager.getInstance());
        private final Keymap defaults = new View(owner, actions, DEFAULT_IDEA_KEYMAP, null);
        private final Keymap mac = new View(owner, actions, MAC_OS_X_10_5_PLUS_KEYMAP, defaults);

        @Override public Keymap getActiveKeymap() { return getKeymap(ActionManager.defaultShortcutProfile()); }

        @Override public Keymap getKeymap(String name) {
            return switch (name) {
                case DEFAULT_IDEA_KEYMAP -> defaults;
                case MAC_OS_X_10_5_PLUS_KEYMAP -> mac;
                default -> null;
            };
        }
    }

    private record View(WeakReference<Application> owner, WeakReference<ActionManager> actions,
                        String name, Keymap parent) implements Keymap {
        private ActionManager manager() {
            var application = owner.get();
            var manager = actions.get();
            if (application == null || application.isDisposed() || manager == null) {
                throw new IllegalStateException("The owning action manager has been released");
            }
            return manager;
        }
        @Override public String getName() { return name; }
        @Override public String getPresentableName() { return name; }
        @Override public Keymap getParent() { return parent; }
        @Override public boolean canModify() { return false; }
        @Override public Collection<String> getActionIdList() { return List.of(getActionIds()); }
        @Override public String[] getActionIds() { return manager().getShortcutActionIds(); }
        @Override public Shortcut[] getShortcuts(String actionId) { return manager().getActionShortcuts(actionId, name); }
        @Override public String[] getActionIds(KeyStroke first) {
            return matching(key -> key.getFirstKeyStroke().equals(first)).toArray(String[]::new);
        }
        @Override public String[] getActionIds(KeyStroke first, KeyStroke second) {
            return getActionIds(new KeyboardShortcut(first, second));
        }
        @Override public String[] getActionIds(Shortcut shortcut) { return getActionIdList(shortcut).toArray(String[]::new); }
        @Override public List<String> getActionIdList(Shortcut shortcut) {
            return Arrays.stream(getActionIds()).filter(id -> Arrays.asList(getShortcuts(id)).contains(shortcut)).toList();
        }
        @Override public Map<String, List<KeyboardShortcut>> getConflicts(String actionId, KeyboardShortcut shortcut) {
            var conflicts = new LinkedHashMap<String, List<KeyboardShortcut>>();
            for (String id : getActionIds(shortcut.getFirstKeyStroke())) {
                if (id.equals(actionId)) continue;
                var matching = Arrays.stream(getShortcuts(id)).filter(KeyboardShortcut.class::isInstance)
                        .map(KeyboardShortcut.class::cast)
                        .filter(key -> key.getFirstKeyStroke().equals(shortcut.getFirstKeyStroke())
                                && (key.getSecondKeyStroke() == null || shortcut.getSecondKeyStroke() == null
                                    || key.getSecondKeyStroke().equals(shortcut.getSecondKeyStroke())))
                        .toList();
                if (!matching.isEmpty()) conflicts.put(id, matching);
            }
            return conflicts;
        }

        private List<String> matching(java.util.function.Predicate<KeyboardShortcut> test) {
            var matches = new ArrayList<String>();
            for (String id : getActionIds()) {
                boolean any = Arrays.stream(getShortcuts(id)).filter(KeyboardShortcut.class::isInstance)
                        .map(KeyboardShortcut.class::cast).anyMatch(test);
                if (any) matches.add(id);
            }
            return matches;
        }
    }
}
