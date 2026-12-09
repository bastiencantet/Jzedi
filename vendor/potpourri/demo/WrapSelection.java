package demo;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.actionSystem.*;

/** Two document writes per caret, committed by the host as a single transaction. */
public final class WrapSelection extends EditorAction {
    public WrapSelection() {
        super(new EditorWriteActionHandler(true) {
            @Override public void executeWriteAction(Editor editor, Caret caret, DataContext context) {
                int start = caret.getSelectionStart();
                int end = caret.getSelectionEnd();
                boolean reversed = caret.getOffset() < caret.getLeadSelectionOffset();
                editor.getDocument().insertString(end, "]");
                editor.getDocument().insertString(start, "[");
                caret.setSelection((reversed ? end : start) + 1, (reversed ? start : end) + 1);
            }
        });
    }
}
