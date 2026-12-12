package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.actionSystem.ShortcutSet;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.SystemInfo;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.KeyStroke;

public final class ShowSearchHeaderAction extends DumbAwareAction {
    private final boolean replace;
    private final ShortcutSet shortcuts;

    public ShowSearchHeaderAction(boolean replace) {
        super(replace ? "Replace" : "Find");
        this.replace = replace;
        int menu = SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        int key = replace && !SystemInfo.isMac ? KeyEvent.VK_R : KeyEvent.VK_F;
        int modifiers = replace && SystemInfo.isMac ? menu | InputEvent.SHIFT_DOWN_MASK : menu;
        var stroke = new KeyboardShortcut(KeyStroke.getKeyStroke(key, modifiers), null);
        shortcuts = () -> new Shortcut[]{stroke};
    }

    @Override public ShortcutSet getShortcutSet() { return shortcuts; }

    @Override public void update(AnActionEvent event) {
        var session = SearchSession.KEY.getData(event.getDataContext());
        event.getPresentation().setEnabled(session != null && session.getComponent() != null);
    }

    @Override public void actionPerformed(AnActionEvent event) {
        var session = SearchSession.KEY.getData(event.getDataContext());
        if (session != null && session.getComponent() != null) session.getComponent().focusSearch(replace);
    }
}
