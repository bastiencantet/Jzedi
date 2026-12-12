package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.actionSystem.ShortcutSet;
import com.intellij.openapi.project.DumbAwareAction;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.KeyStroke;

public abstract class PrevNextOccurrenceAction extends DumbAwareAction {
    protected final boolean mySearch;
    private final ShortcutSet shortcuts;

    protected PrevNextOccurrenceAction(String title, boolean search, boolean next) {
        super(title);
        mySearch = search;
        int modifiers = next ? 0 : InputEvent.SHIFT_DOWN_MASK;
        var shortcut = new KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_F3, modifiers), null);
        shortcuts = () -> new Shortcut[]{shortcut};
    }

    @Override public ShortcutSet getShortcutSet() { return shortcuts; }

    @Override public void update(AnActionEvent event) {
        var session = SearchSession.KEY.getData(event.getDataContext());
        event.getPresentation().setEnabled(session != null && !session.isSearchInProgress() && session.hasMatches());
    }
}
