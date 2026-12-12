package com.intellij.openapi.keymap;

import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import javax.swing.KeyStroke;

public interface Keymap {
    String getName();
    String getPresentableName();
    Keymap getParent();
    boolean canModify();
    Collection<String> getActionIdList();
    String[] getActionIds();
    Shortcut[] getShortcuts(String actionId);
    String[] getActionIds(KeyStroke first);
    String[] getActionIds(KeyStroke first, KeyStroke second);
    String[] getActionIds(Shortcut shortcut);
    List<String> getActionIdList(Shortcut shortcut);
    Map<String, List<KeyboardShortcut>> getConflicts(String actionId, KeyboardShortcut shortcut);
}
