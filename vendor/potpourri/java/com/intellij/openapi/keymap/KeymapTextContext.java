package com.intellij.openapi.keymap;

import static java.awt.event.InputEvent.*;
import static java.awt.event.KeyEvent.*;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.util.InvalidDataException;
import com.intellij.openapi.util.SystemInfo;
import java.awt.event.KeyEvent;
import java.util.StringJoiner;
import javax.swing.KeyStroke;

@SuppressWarnings("deprecation")
public class KeymapTextContext {
    public String getShortcutText(String actionId) {
        var key = ActionManager.getInstance().getKeyboardShortcut(actionId);
        return key == null ? "No shortcut" : getShortcutText(key);
    }

    public String getShortcutText(Shortcut shortcut) {
        if (shortcut instanceof KeyboardShortcut key) {
            String first = getKeystrokeText(key.getFirstKeyStroke());
            return key.getSecondKeyStroke() == null ? first : first + ", " + getKeystrokeText(key.getSecondKeyStroke());
        }
        if (shortcut instanceof MouseShortcut mouse) return getMouseShortcutText(mouse);
        if (shortcut instanceof KeyboardModifierGestureShortcut gesture) {
            return (gesture.getType() == KeyboardGestureAction.ModifierType.hold ? "Hold " : "Press, release and hold ")
                    + getKeystrokeText(gesture.getStroke());
        }
        throw new IllegalArgumentException("Unrecognized shortcut type " + shortcut.getClass().getName());
    }

    public String getMouseShortcutText(MouseShortcut mouse) {
        var prefix = modifierPrefix(mouse.getModifiers());
        return prefix + switch (mouse.getButton()) {
            case MouseShortcut.BUTTON_WHEEL_UP -> "Wheel up";
            case MouseShortcut.BUTTON_WHEEL_DOWN -> "Wheel down";
            default -> (mouse.getClickCount() == 2 ? "Double click" : "Click") + " Button" + mouse.getButton();
        };
    }

    private boolean nativeMac() { return SystemInfo.isMac && !isSimplifiedMacShortcuts(); }
    public boolean isSimplifiedMacShortcuts() {
        return SystemInfo.isMac && Boolean.getBoolean("ide.macos.disable.native.shortcut.symbols");
    }

    public String getKeystrokeText(KeyStroke key) {
        if (key == null) return "";
        if (nativeMac()) return MacKeymapUtil.getKeyStrokeText(key);
        return modifierPrefix(key.getModifiers()) + getKeyText(key.getKeyCode());
    }

    public String getKeyText(int code) {
        return nativeMac() ? MacKeymapUtil.getKeyText(code) : literalOrName(code);
    }

    static String literalOrName(int code) {
        return switch (code) {
            case VK_BACK_QUOTE -> "`";
            case VK_QUOTE -> "'";
            case VK_MINUS -> "-";
            case VK_EQUALS -> "=";
            case VK_SEMICOLON -> ";";
            case VK_COMMA -> ",";
            case VK_PERIOD, VK_DECIMAL -> ".";
            case VK_SLASH -> "/";
            case VK_BACK_SLASH -> "\\";
            case VK_OPEN_BRACKET -> "[";
            case VK_CLOSE_BRACKET -> "]";
            default -> KeyEvent.getKeyText(code);
        };
    }

    private static int oldMask(int mask) {
        int canonical = new MouseShortcut(1, mask, 1).getModifiers();
        int result = 0;
        if ((canonical & CTRL_DOWN_MASK) != 0) result |= CTRL_MASK;
        if ((canonical & ALT_DOWN_MASK) != 0) result |= ALT_MASK;
        if ((canonical & SHIFT_DOWN_MASK) != 0) result |= SHIFT_MASK;
        if ((canonical & META_DOWN_MASK) != 0) result |= META_MASK;
        if ((canonical & ALT_GRAPH_DOWN_MASK) != 0) result |= ALT_GRAPH_MASK;
        return result;
    }

    String modifiersText(int mask) {
        if (nativeMac()) return MacKeymapUtil.getModifiersText(oldMask(mask), null);
        int value = oldMask(mask);
        var parts = new StringJoiner("+");
        if ((value & META_MASK) != 0) parts.add(SystemInfo.isMac ? "Cmd" : "Meta");
        if ((value & CTRL_MASK) != 0) parts.add("Ctrl");
        if ((value & ALT_MASK) != 0) parts.add("Alt");
        if ((value & SHIFT_MASK) != 0) parts.add("Shift");
        if ((value & ALT_GRAPH_MASK) != 0) parts.add("Alt Graph");
        return parts.toString();
    }

    private String modifierPrefix(int mask) {
        var modifiers = modifiersText(mask);
        return modifiers.isEmpty() || nativeMac() ? modifiers : modifiers + "+";
    }

    public MouseShortcut parseMouseShortcut(String text) throws InvalidDataException {
        int modifiers = 0, button = 0, count = 1;
        for (String token : text.trim().split("\\s+")) {
            switch (token) {
                case "shift" -> modifiers |= SHIFT_DOWN_MASK;
                case "ctrl", "control" -> modifiers |= CTRL_DOWN_MASK;
                case "alt" -> modifiers |= ALT_DOWN_MASK;
                case "meta" -> modifiers |= META_DOWN_MASK;
                case "altGraph" -> modifiers |= ALT_GRAPH_DOWN_MASK;
                case "doubleClick" -> count = 2;
                default -> {
                    if (button != 0 || !token.startsWith("button")) throw new InvalidDataException("Invalid mouse shortcut");
                    try { button = Integer.parseInt(token.substring("button".length())); }
                    catch (NumberFormatException invalid) { throw new InvalidDataException(invalid); }
                    if (button <= 0) throw new InvalidDataException("Invalid button");
                }
            }
        }
        if (button == 0) throw new InvalidDataException("Missing mouse button");
        return new MouseShortcut(button, modifiers, count);
    }

    public String getMouseShortcutString(MouseShortcut shortcut) {
        var words = new StringJoiner(" ");
        int mask = shortcut.getModifiers();
        if ((mask & SHIFT_DOWN_MASK) != 0) words.add("shift");
        if ((mask & CTRL_DOWN_MASK) != 0) words.add("control");
        if ((mask & META_DOWN_MASK) != 0) words.add("meta");
        if ((mask & ALT_DOWN_MASK) != 0) words.add("alt");
        if ((mask & ALT_GRAPH_DOWN_MASK) != 0) words.add("altGraph");
        words.add("button" + shortcut.getButton());
        if (shortcut.getClickCount() == 2) words.add("doubleClick");
        return words.toString();
    }
}
