package com.intellij.openapi.actionSystem;

import com.intellij.openapi.actionSystem.ex.ActionUtil;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

final class ComponentShortcuts {
    private final Map<AnAction, List<KeyStroke>> registrations = new IdentityHashMap<>();
    private final Map<KeyStroke, Slot> slots = new HashMap<>();

    private record Slot(Object previousBinding, List<AnAction> actions) {}

    static Runnable register(JComponent component, AnAction action, ShortcutSet shortcuts) {
        remove(component, action);
        var keystrokes = Arrays.stream(shortcuts.getShortcuts())
                .filter(KeyboardShortcut.class::isInstance)
                .map(KeyboardShortcut.class::cast)
                .filter(shortcut -> shortcut.getSecondKeyStroke() == null)
                .map(KeyboardShortcut::getFirstKeyStroke).distinct().toList();
        if (keystrokes.isEmpty()) return () -> {};
        var state = (ComponentShortcuts) component.getClientProperty(ComponentShortcuts.class);
        if (state == null) {
            state = new ComponentShortcuts();
            component.putClientProperty(ComponentShortcuts.class, state);
        }
        var input = component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        var localKeys = input.keys();
        for (var stroke : keystrokes) {
            var slot = state.slots.computeIfAbsent(stroke, key -> {
                boolean local = localKeys != null && Arrays.asList(localKeys).contains(key);
                return new Slot(local ? input.get(key) : null, new ArrayList<>());
            });
            slot.actions().add(action);
            input.put(stroke, action);
        }
        state.registrations.put(action, keystrokes);
        component.getActionMap().put(action, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                var current = EventQueue.getCurrentEvent();
                ActionUtil.invokeAction(action, component, "KeyboardShortcut",
                        current instanceof InputEvent inputEvent ? inputEvent : null, null);
            }
        });
        var registeredState = state;
        return () -> {
            if (component.getClientProperty(ComponentShortcuts.class) == registeredState
                    && registeredState.registrations.get(action) == keystrokes) {
                remove(component, action);
            }
        };
    }

    static void remove(JComponent component, AnAction action) {
        var state = (ComponentShortcuts) component.getClientProperty(ComponentShortcuts.class);
        if (state == null) return;
        var keys = state.registrations.remove(action);
        if (keys == null) return;
        var input = component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        for (var key : keys) {
            var slot = state.slots.get(key);
            var active = slot.actions();
            active.removeIf(registered -> registered == action);
            if (input.get(key) == action) {
                Object replacement = active.isEmpty() ? slot.previousBinding() : active.get(active.size() - 1);
                if (replacement == null) input.remove(key);
                else input.put(key, replacement);
            }
            if (active.isEmpty()) state.slots.remove(key);
        }
        component.getActionMap().remove(action);
        if (state.registrations.isEmpty()) component.putClientProperty(ComponentShortcuts.class, null);
    }
}
