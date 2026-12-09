package demo;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.actionSystem.*;
import com.intellij.openapi.ui.Messages;
import java.util.ArrayList;

/** Exercises per-caret dispatch without making changes to the document. */
public final class SelectionSummary extends EditorAction {
    public SelectionSummary() {
        super(new EditorActionHandler.ForEachCaret() {
            private final ArrayList<String> summaries = new ArrayList<>();
            @Override protected void doExecute(Editor editor, Caret caret, DataContext context) {
                if (CommonDataKeys.CARET.getData(context) != caret || editor.getCaretModel().getCurrentCaret() != caret)
                    throw new IllegalStateException("Inconsistent current caret");
                summaries.add(caret.getOffset() + ": " + editor.getSelectionModel().getSelectedText());
                if (summaries.size() == editor.getCaretModel().getCaretCount())
                    Messages.showInfoMessage(String.join("\n", summaries), "Selection Summary");
            }
        });
    }
}
