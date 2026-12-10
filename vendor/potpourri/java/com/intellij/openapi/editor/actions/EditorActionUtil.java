package com.intellij.openapi.editor.actions;

import com.intellij.openapi.editor.*;

public final class EditorActionUtil {
    private EditorActionUtil() {}
    public static void makePositionVisible(Editor editor, int offset) {
        java.util.Objects.checkIndex(offset, editor.getDocument().getTextLength() + 1);
        if (editor.getCaretModel().getOffset() == offset)
            editor.getScrollingModel().scrollToCaret(ScrollType.RELATIVE);
    }
}
