package com.intellij.openapi.editor.ex.util;

import com.intellij.openapi.editor.Editor;
import javax.swing.JTextArea;

public final class EditorUtil {
    private EditorUtil() {}
    public static int getTabSize(Editor editor) {
        return editor.getContentComponent() instanceof JTextArea area ? area.getTabSize() : 4;
    }
}
