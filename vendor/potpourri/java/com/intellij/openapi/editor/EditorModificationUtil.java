package com.intellij.openapi.editor;

import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.util.Producer;
import java.awt.datatransfer.*;
import java.io.IOException;

public final class EditorModificationUtil {
    private EditorModificationUtil() {}

    public static Transferable getContentsToPasteToEditor(Producer<? extends Transferable> producer) {
        return producer == null ? CopyPasteManager.getInstance().getContents() : producer.produce();
    }
    public static String getStringContent(Transferable source) {
        if (source == null || !source.isDataFlavorSupported(DataFlavor.stringFlavor)) return null;
        try {
            Object value = source.getTransferData(DataFlavor.stringFlavor);
            return value instanceof String text ? text : null;
        } catch (IOException | UnsupportedFlavorException ignored) { return null; }
    }
    public static void deleteSelectedText(Editor editor) {
        if (editor.getCaretModel().getCurrentCaret().hasSelection())
            insertStringAtCaret(editor, "", false, true);
    }
    public static int insertStringAtCaret(Editor editor, String text, boolean processOverwriteMode, boolean moveCaret) {
        Caret caret = editor.getCaretModel().getCurrentCaret();
        int start = caret.getSelectionStart();
        editor.getDocument().replaceString(start, caret.getSelectionEnd(), text);
        int end = start + text.length();
        caret.moveToOffset(moveCaret ? end : start);
        caret.removeSelection();
        return end;
    }
}
