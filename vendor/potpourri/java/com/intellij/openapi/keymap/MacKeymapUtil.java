package com.intellij.openapi.keymap;

import static java.awt.event.InputEvent.*;
import static java.awt.event.KeyEvent.*;

import java.util.StringJoiner;
import javax.swing.KeyStroke;

@SuppressWarnings("deprecation")
public final class MacKeymapUtil {
    public static final String ESCAPE = "\u238b";
    public static final String TAB = "\u21e5";
    public static final String TAB_BACK = "\u21e4";
    public static final String CAPS_LOCK = "\u21ea";
    public static final String SHIFT = "\u21e7";
    public static final String CONTROL = "\u2303";
    public static final String OPTION = "\u2325";
    public static final String APPLE = "\uf8ff";
    public static final String COMMAND = "\u2318";
    public static final String SPACE = "\u2423";
    public static final String RETURN = "\u23ce";
    public static final String BACKSPACE = "\u232b";
    public static final String DELETE = "\u2326";
    public static final String HOME = "\u2196";
    public static final String END = "\u2198";
    public static final String PAGE_UP = "\u21de";
    public static final String PAGE_DOWN = "\u21df";
    public static final String UP = "\u2191";
    public static final String DOWN = "\u2193";
    public static final String LEFT = "\u2190";
    public static final String RIGHT = "\u2192";
    public static final String CLEAR = "\u2327";
    public static final String NUMBER_LOCK = "\u21ed";
    public static final String ENTER = "\u2324";
    public static final String EJECT = "\u23cf";
    public static final String POWER3 = "\u233d";
    public static final String NUM_PAD = "\u2328";

    public static String getModifiersText(int modifiers, String separator) {
        var parts = new StringJoiner(separator == null ? "" : separator);
        if ((modifiers & CTRL_MASK) != 0) parts.add(CONTROL);
        if ((modifiers & ALT_MASK) != 0) parts.add(OPTION);
        if ((modifiers & SHIFT_MASK) != 0) parts.add(SHIFT);
        if ((modifiers & ALT_GRAPH_MASK) != 0) parts.add("Alt Graph");
        if ((modifiers & META_MASK) != 0) parts.add(COMMAND);
        return parts.toString();
    }

    public static String getKeyModifiersTextForMacOSLeopard(int modifiers) {
        return ((modifiers & META_MASK) != 0 ? COMMAND : "") + getModifiersText(modifiers & ~META_MASK, null);
    }

    public static String getKeyText(int code) {
        if (code >= VK_NUMPAD0 && code <= VK_NUMPAD9) return NUM_PAD + (code - VK_NUMPAD0);
        return switch (code) {
            case VK_UNDEFINED -> "fn";
            case VK_ESCAPE -> ESCAPE;
            case VK_TAB -> TAB;
            case VK_CAPS_LOCK -> CAPS_LOCK;
            case VK_ENTER -> RETURN;
            case VK_BACK_SPACE -> BACKSPACE;
            case VK_DELETE -> DELETE;
            case VK_HOME -> HOME;
            case VK_END -> END;
            case VK_PAGE_UP -> PAGE_UP;
            case VK_PAGE_DOWN -> PAGE_DOWN;
            case VK_UP, VK_KP_UP -> UP;
            case VK_DOWN, VK_KP_DOWN -> DOWN;
            case VK_LEFT, VK_KP_LEFT -> LEFT;
            case VK_RIGHT, VK_KP_RIGHT -> RIGHT;
            case VK_NUM_LOCK -> NUMBER_LOCK;
            case VK_SUBTRACT -> NUM_PAD + "-";
            case VK_ADD -> NUM_PAD + "+";
            case VK_MULTIPLY -> NUM_PAD + "*";
            case VK_DIVIDE -> NUM_PAD + "/";
            case VK_DECIMAL -> NUM_PAD + ".";
            default -> KeymapTextContext.literalOrName(code);
        };
    }

    public static String getKeyStrokeText(KeyStroke stroke, String separator, boolean compactModifiers) {
        var modifiers = getModifiersText(stroke.getModifiers(), compactModifiers ? null : separator);
        String key = KeymapUtil.getKeyText(stroke.getKeyCode());
        return modifiers.isEmpty() ? key : modifiers + (separator == null ? "" : separator) + key;
    }

    public static String getKeyStrokeText(KeyStroke stroke) { return getKeyStrokeText(stroke, null, true); }
}
