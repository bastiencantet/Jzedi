package com.intellij.openapi.actionSystem;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.util.Disposer;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import potpourri.WindowPool;

final class ComponentShortcuts {
    private final Map<AnAction, Registration> registrations = new IdentityHashMap<>();
    private final List<AnAction> actionOrder = new ArrayList<>();
    private final Map<KeyStroke, Slot> slots = new HashMap<>();

    private record Slot(Object previousBinding, List<AnAction> actions) {}

    static void register(JComponent component, AnAction action, ShortcutSet shortcuts, Disposable parent) {
        remove(component, action);
        var keystrokes = Arrays.stream(shortcuts.getShortcuts())
                .filter(KeyboardShortcut.class::isInstance)
                .map(KeyboardShortcut.class::cast)
                .filter(shortcut -> shortcut.getSecondKeyStroke() == null)
                .map(KeyboardShortcut::getFirstKeyStroke).distinct().toList();
        if (keystrokes.isEmpty()) return;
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
        var registration = new Registration(state, component, action, keystrokes);
        state.registrations.put(action, registration);
        state.actionOrder.add(action);
        component.putClientProperty(AnAction.ACTIONS_KEY, List.copyOf(state.actionOrder));
        component.getActionMap().put(action, registration);
        if (parent != null) registration.attach(parent);
    }

    static void remove(JComponent component, AnAction action) {
        var state = (ComponentShortcuts) component.getClientProperty(ComponentShortcuts.class);
        if (state == null) return;
        var registration = state.registrations.get(action);
        if (registration == null) return;
        registration.remove();
    }

    private void unbind(Registration registration) {
        var component = registration.component;
        var action = registration.action;
        if (registrations.get(action) != registration) return;
        registrations.remove(action);
        actionOrder.removeIf(existing -> existing == action);
        component.putClientProperty(AnAction.ACTIONS_KEY, actionOrder.isEmpty() ? null : List.copyOf(actionOrder));
        var input = component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        for (var key : registration.keys) {
            var slot = slots.get(key);
            var active = slot.actions();
            active.removeIf(registered -> registered == action);
            if (input.get(key) == action) {
                Object replacement = active.isEmpty() ? slot.previousBinding() : active.get(active.size() - 1);
                if (replacement == null) input.remove(key);
                else input.put(key, replacement);
            }
            if (active.isEmpty()) slots.remove(key);
        }
        if (component.getActionMap().get(action) == registration) component.getActionMap().remove(action);
        if (registrations.isEmpty()) component.putClientProperty(ComponentShortcuts.class, null);
    }

    private static final class Registration extends AbstractAction implements Disposable {
        private final ComponentShortcuts state;
        private final JComponent component;
        private final AnAction action;
        private final List<KeyStroke> keys;
        private final ClassLoader loader = WindowPool.pluginCallerLoader();
        private volatile boolean retired;
        private Runnable detach;
        private boolean dispatching;

        Registration(ComponentShortcuts state, JComponent component, AnAction action, List<KeyStroke> keys) {
            this.state = state;
            this.component = component;
            this.action = action;
            this.keys = keys;
        }

        void attach(Disposable parent) {
            Runnable release;
            try {
                release = Disposer.registerWithDisposal(parent, this);
            } catch (IllegalStateException disposed) {
                dispose();
                return;
            }
            synchronized (this) {
                if (!retired) {
                    detach = release;
                    return;
                }
            }
            release.run();
        }

        void remove() {
            Runnable release;
            synchronized (this) {
                retired = true;
                release = detach;
                detach = null;
            }
            state.unbind(this);
            if (release != null) release.run();
        }

        @Override public void dispose() {
            synchronized (this) {
                if (retired) return;
                retired = true;
                detach = null;
            }
            if (SwingUtilities.isEventDispatchThread()) state.unbind(this);
            else SwingUtilities.invokeLater(() -> state.unbind(this));
        }

        private boolean owns(KeyStroke key) {
            return !retired && state.registrations.get(action) == this
                    && component.getActionMap().get(action) == this
                    && component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(key) == action;
        }

        @Override public void actionPerformed(ActionEvent event) {
            if (!SwingUtilities.isEventDispatchThread()) {
                SwingUtilities.invokeLater(() -> actionPerformed(event));
                return;
            }
            if (retired || dispatching) return;
            var input = EventQueue.getCurrentEvent();
            KeyStroke key;
            if (input instanceof KeyEvent keyEvent) {
                var stroke = KeyStroke.getKeyStrokeForEvent(keyEvent);
                // Swing tries the extended key code before the regular one on press and release.
                var extended = keyEvent.getExtendedKeyCode();
                var extendedStroke = keyEvent.getID() != KeyEvent.KEY_TYPED && extended != KeyEvent.VK_UNDEFINED
                        ? KeyStroke.getKeyStroke(extended, keyEvent.getModifiersEx(),
                                keyEvent.getID() == KeyEvent.KEY_RELEASED) : null;
                key = extendedStroke != null && keys.contains(extendedStroke) && owns(extendedStroke)
                        ? extendedStroke : stroke;
            } else {
                // A direct Swing action invocation does not carry a KeyEvent.
                key = keys.stream().filter(this::owns).findFirst().orElse(null);
            }
            if (key == null || !keys.contains(key) || !owns(key)) return;
            // Keep the Swing binding enabled so a disabled plugin action cannot fall through to a peer.
            dispatching = true;
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(loader);
                ActionUtil.invokeComponentShortcut(action, component, input instanceof InputEvent eventInput
                        ? eventInput : null, () -> owns(key));
            } finally {
                thread.setContextClassLoader(previous);
                dispatching = false;
            }
        }
    }
}
