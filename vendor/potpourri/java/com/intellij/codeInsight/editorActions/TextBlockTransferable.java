package com.intellij.codeInsight.editorActions;

import com.intellij.openapi.editor.Editor;

public class TextBlockTransferable {
    public static String convertLineSeparators(Editor editor, String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }
}
