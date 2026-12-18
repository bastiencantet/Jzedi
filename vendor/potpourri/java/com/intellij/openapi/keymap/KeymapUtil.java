package com.intellij.openapi.keymap;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.util.InvalidDataException;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.util.registry.Registry;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

/** Text formatting is stateless. Active bindings always come from the caller's worker. */
public final class KeymapUtil {
    private static final KeymapTextContext TEXT = new KeymapTextContext();

    private KeymapUtil() {}

    public static String getShortcutText(ShortcutSet set) { return getPreferredShortcutText(set.getShortcuts()); }
    public static String getShortcutText(String actionId) { return TEXT.getShortcutText(actionId); }
    public static String getShortcutTextOrNull(String actionId) {
        var shortcut = ActionManager.getInstance().getKeyboardShortcut(actionId);
        return shortcut == null ? null : getShortcutText(shortcut);
    }
    public static String getShortcutText(Shortcut shortcut) { return TEXT.getShortcutText(shortcut); }
    public static String getMouseShortcutText(MouseShortcut shortcut) { return TEXT.getMouseShortcutText(shortcut); }
    public static String getKeystrokeText(KeyStroke stroke) { return TEXT.getKeystrokeText(stroke); }
    public static String getKeyText(int code) { return TEXT.getKeyText(code); }
    public static boolean isSimplifiedMacShortcuts() { return TEXT.isSimplifiedMacShortcuts(); }
    public static String getModifiersText(int modifiers) { return TEXT.modifiersText(modifiers); }

    public static ShortcutSet getActiveKeymapShortcuts(String actionId) {
        return getActiveKeymapShortcuts(actionId, KeymapManager.getInstance());
    }

    public static ShortcutSet getActiveKeymapShortcuts(String actionId, KeymapManager manager) {
        if (manager == null || actionId == null) return CustomShortcutSet.EMPTY;
        var keys = manager.getActiveKeymap().getShortcuts(actionId);
        return keys.length == 0 ? CustomShortcutSet.EMPTY : new CustomShortcutSet(keys);
    }

    public static Shortcut getPrimaryShortcut(String actionId) {
        var keys = getActiveKeymapShortcuts(actionId).getShortcuts();
        return keys.length == 0 ? null : keys[0];
    }

    public static String getFirstKeyboardShortcutText(String id) { return getFirstKeyboardShortcutText(getActiveKeymapShortcuts(id)); }
    public static String getFirstKeyboardShortcutText(AnAction action) { return getFirstKeyboardShortcutText(action.getShortcutSet()); }
    public static String getFirstKeyboardShortcutText(ShortcutSet set) {
        for (var key : set.getShortcuts()) if (key instanceof KeyboardShortcut) return getShortcutText(key);
        return "";
    }

    public static String getFirstMouseShortcutText(String actionId) {
        for (var shortcut : getActiveKeymapShortcuts(actionId).getShortcuts())
            if (shortcut instanceof MouseShortcut mouse) return getMouseShortcutText(mouse);
        return "";
    }

    public static boolean isEventForAction(KeyEvent event, String actionId) {
        var stroke = KeyStroke.getKeyStrokeForEvent(event);
        for (var shortcut : getActiveKeymapShortcuts(actionId).getShortcuts())
            if (shortcut instanceof KeyboardShortcut key && stroke.equals(key.getFirstKeyStroke())) return true;
        return false;
    }

    public static String getPreferredShortcutText(Shortcut[] shortcuts) {
        for (var shortcut : shortcuts) if (shortcut instanceof KeyboardShortcut) return getShortcutText(shortcut);
        return shortcuts.length == 0 ? "" : getShortcutText(shortcuts[0]);
    }

    public static String getShortcutsText(Shortcut[] shortcuts) {
        return Arrays.stream(shortcuts).map(KeymapUtil::getShortcutText).collect(Collectors.joining(" "));
    }

    public static MouseShortcut parseMouseShortcut(String text) throws InvalidDataException {
        return TEXT.parseMouseShortcut(text);
    }

    public static String getMouseShortcutString(MouseShortcut shortcut) { return TEXT.getMouseShortcutString(shortcut); }

    public static KeyStroke getKeyStroke(String text) {
        int last = text.length() - 1;
        if (last > 0 && text.charAt(last - 1) == ' ' && Character.isLowerCase(text.charAt(last))
                && !text.contains("typed ")) {
            text = text.substring(0, last) + Character.toUpperCase(text.charAt(last));
        }
        KeyStroke stroke = KeyStroke.getKeyStroke(text);
        if (stroke != null || last < 1 || text.charAt(last - 1) != ' ') return stroke;
        int code = KeyEvent.getExtendedKeyCodeForChar(text.charAt(last));
        var probe = KeyStroke.getKeyStroke(text.substring(0, last) + "A");
        return code == KeyEvent.VK_UNDEFINED || probe == null ? null
                : KeyStroke.getKeyStroke(code, probe.getModifiers(), probe.isOnKeyRelease());
    }

    public static KeyStroke getKeyStroke(ShortcutSet set) {
        var keys = set.getShortcuts();
        return keys.length > 0 && keys[0] instanceof KeyboardShortcut key && key.getSecondKeyStroke() == null
                ? key.getFirstKeyStroke() : null;
    }

    public static Collection<KeyStroke> getKeyStrokes(ShortcutSet set) {
        var keys = new LinkedHashSet<KeyStroke>();
        for (var item : set.getShortcuts()) {
            if (item instanceof KeyboardShortcut key && key.getSecondKeyStroke() == null)
                keys.add(key.getFirstKeyStroke());
        }
        return keys;
    }

    public static boolean isEmacsKeymap() { return isEmacsKeymap(KeymapManager.getInstance().getActiveKeymap()); }
    public static boolean isEmacsKeymap(Keymap keymap) {
        var seen = Collections.newSetFromMap(new IdentityHashMap<Keymap, Boolean>());
        for (var current = keymap; current != null && seen.add(current); current = current.getParent()) {
            if ("Emacs".equalsIgnoreCase(current.getName())) return true;
        }
        return false;
    }

    public static boolean isTooltipRequest(KeyEvent event) {
        String configured = com.intellij.openapi.util.registry.RegistryManager.getInstance()
                .stringValue("ide.forcedShowTooltip", "");
        if (configured == null || configured.isBlank()) return false;
        for (String token : configured.split("[,; ]+")) {
            int code = switch (token.toLowerCase(java.util.Locale.ROOT)) {
                case "control", "ctrl" -> KeyEvent.VK_CONTROL;
                case "alt" -> KeyEvent.VK_ALT;
                case "shift" -> KeyEvent.VK_SHIFT;
                case "meta", "cmd" -> KeyEvent.VK_META;
                default -> KeyEvent.VK_UNDEFINED;
            };
            if (code != KeyEvent.VK_UNDEFINED && event.getKeyCode() == code) return true;
        }
        return false;
    }

    public static String createTooltipText(String text, String actionId) {
        return tooltip(text, getFirstKeyboardShortcutText(actionId));
    }
    public static String createTooltipText(String text, AnAction action) {
        return tooltip(text, getFirstKeyboardShortcutText(action));
    }
    private static String tooltip(String text, String binding) {
        String label = text == null ? "" : text;
        int end = label.length();
        while (end > 0 && label.charAt(end - 1) == '.') --end;
        return label.substring(0, end) + (binding.isEmpty() ? "" : " (" + binding + ")");
    }

    public static boolean matchActionMouseShortcutsModifiers(Keymap keymap, int modifiers, String id) {
        int mask = new MouseShortcut(1, modifiers, 1).getModifiers();
        for (var item : keymap.getShortcuts(id)) if (item instanceof MouseShortcut mouse && mouse.getModifiers() == mask)
            return true;
        return false;
    }

    public static MouseShortcut createMouseShortcut(MouseEvent event) {
        int button = MouseShortcut.getButton(event);
        int mask = event.getModifiersEx();
        if (button == 0 && event.getID() == MouseEvent.MOUSE_DRAGGED) {
            if ((mask & InputEvent.BUTTON1_DOWN_MASK) != 0) button = MouseEvent.BUTTON1;
            else if ((mask & InputEvent.BUTTON2_DOWN_MASK) != 0) button = MouseEvent.BUTTON2;
        }
        return new MouseShortcut(button, mask, 1);
    }

    public static boolean reassignAction(JComponent target, KeyStroke from, KeyStroke to, int condition) {
        return reassignAction(target, from, to, condition, true);
    }

    public static boolean reassignAction(JComponent target, KeyStroke from, KeyStroke to, int condition, boolean redispatch) {
        var previous = target.getActionForKeyStroke(from);
        if (previous == null) return false;
        if (to != null) target.registerKeyboardAction(previous, to, condition);
        if (redispatch) {
            target.registerKeyboardAction(e -> {
                var parent = target.getParent();
                if (parent == null) return;
                var copy = new KeyEvent(parent, from.isOnKeyRelease() ? KeyEvent.KEY_RELEASED : KeyEvent.KEY_PRESSED,
                        e.getWhen(), from.getModifiers(), from.getKeyCode(), from.getKeyChar());
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(parent, copy);
            }, from, condition);
        } else target.unregisterKeyboardAction(from);
        return true;
    }

    public static ShortcutSet filterKeyStrokes(ShortcutSet set, KeyStroke... excluded) {
        var removed = Arrays.asList(excluded);
        return new CustomShortcutSet(Arrays.stream(set.getShortcuts())
                .filter(key -> !(key instanceof KeyboardShortcut keyboard && removed.contains(keyboard.getFirstKeyStroke())))
                .toArray(Shortcut[]::new));
    }

    public static CustomShortcutSet getMnemonicAsShortcut(int code) { return getShortcutsForMnemonicCode(code); }
    public static CustomShortcutSet getShortcutsForMnemonicChar(char value) {
        return getShortcutsForMnemonicCode(KeyEvent.getExtendedKeyCodeForChar(Character.toUpperCase(value)));
    }
    public static CustomShortcutSet getShortcutsForMnemonicCode(int code) {
        if (code == KeyEvent.VK_UNDEFINED) return CustomShortcutSet.EMPTY;
        var alt = new KeyboardShortcut(KeyStroke.getKeyStroke(code, InputEvent.ALT_DOWN_MASK), null);
        if (!SystemInfo.isMac) return new CustomShortcutSet(alt);
        var controlAlt = new KeyboardShortcut(KeyStroke.getKeyStroke(code,
                InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK), null);
        return Registry.is("ide.mac.alt.mnemonic.without.ctrl", false)
                ? new CustomShortcutSet(controlAlt, alt) : new CustomShortcutSet(controlAlt);
    }
}
