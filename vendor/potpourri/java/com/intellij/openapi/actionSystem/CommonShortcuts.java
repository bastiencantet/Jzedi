package com.intellij.openapi.actionSystem;

import com.intellij.openapi.util.SystemInfo;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.KeyStroke;

public final class CommonShortcuts {
    private CommonShortcuts() {}

    public static ShortcutSet getNew() {
        int command = SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        return () -> new Shortcut[]{new KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_N, command), null)};
    }
}
