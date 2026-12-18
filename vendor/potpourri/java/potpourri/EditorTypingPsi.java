package potpourri;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;

/** Refreshes an attached plain-text snapshot during an explicitly requested typing action. */
public final class EditorTypingPsi {
    private EditorTypingPsi() {}

    public static PsiFile currentFile(Editor editor, Project project) {
        var document = editor.getDocument();
        var manager = PsiDocumentManager.getInstance(project);
        var current = manager.getPsiFile(document);
        if (current == null && editor instanceof EditorSnapshot snapshot
                && snapshot.canRefreshTypingPsi() && !manager.isCommitted(document)) {
            manager.commitDocument(document);
            current = manager.getPsiFile(document);
        }
        return current;
    }
}
