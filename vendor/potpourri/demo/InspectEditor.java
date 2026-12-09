package demo;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;

/** Read-only example using only public IntelliJ API names. */
public final class InspectEditor extends AnAction {
    @Override public void update(AnActionEvent event) {
        Editor editor = event.getData(CommonDataKeys.EDITOR);
        event.getPresentation().setEnabledAndVisible(editor != null && editor.getSelectionModel().hasSelection());
    }

    @Override public void actionPerformed(AnActionEvent event) {
        DataContext context = event.getDataContext();
        Editor editor = CommonDataKeys.EDITOR.getData(context);
        Document document = editor.getDocument();
        SelectionModel selection = editor.getSelectionModel();
        VirtualFile file = event.getData(CommonDataKeys.VIRTUAL_FILE);
        Caret caret = event.getRequiredData(CommonDataKeys.CARET);
        if (context.getData("editor") != editor || editor.getCaretModel().getPrimaryCaret() != caret ||
            event.getRequiredData(CommonDataKeys.PSI_FILE).getVirtualFile() != file ||
            FileDocumentManager.getInstance().getFile(document) != file ||
            file != null && FileDocumentManager.getInstance().getDocument(file) != document)
            throw new IllegalStateException("Inconsistent editor context");
        int line = document.getLineNumber(caret.getOffset());
        String activeLine = document.getText(new TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)));
        Messages.showInfoMessage(event.getProject(),
            (file == null ? "Untitled" : file.getPath()) +
            "\nLine " + (line + 1) + " of " + document.getLineCount() + " · " + activeLine +
            "\nCarets: " + editor.getCaretModel().getCaretCount() +
            "\nAnchor: " + selection.getLeadSelectionOffset() + " · Caret: " + caret.getOffset() +
            "\nPrimary: " + selection.getSelectedText() +
            "\nAll: " + selection.getSelectedText(true), "Inspect Editor");
    }
}
