package com.intellij.psi;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.function.Supplier;

/** One Java action owns one project and one parsed document. */
public abstract class PsiDocumentManager {
    private static volatile PsiDocumentManager instance;
    private final Project project;

    protected PsiDocumentManager(Project project) { this.project = project; }

    public static PsiDocumentManager getInstance(Project project) {
        var current = instance;
        if (current == null || current.project != project)
            throw new IllegalStateException("No PSI snapshot for this project");
        return current;
    }

    public static void commitIfAttached(Project project) {
        var current = instance;
        if (current != null && current.project == project) current.commitAllDocuments();
    }

    static PsiFile findSnapshot(Project project, VirtualFile file) {
        var current = instance;
        return current != null && current.project == project ? current.findFile(file) : null;
    }

    PsiFile findFile(VirtualFile file) { return null; }

    public static void attach(Project project, Document document, Supplier<PsiFile> current, Runnable refresh) {
        instance = new PsiDocumentManager(project) {
            public Document getDocument(PsiFile key) { return key == current.get() ? document : null; }
            public PsiFile getPsiFile(Document key) {
                PsiFile file = current.get();
                return key == document && file.isValid() ? file : null;
            }
            @Override PsiFile findFile(VirtualFile key) {
                PsiFile file = getPsiFile(document);
                return file != null && file.getVirtualFile() == key ? file : null;
            }
            public void commitDocument(Document key) {
                if (key != document) throw new IllegalArgumentException("Unknown document");
                if (!isCommitted(document)) refresh.run();
            }
            public Document[] getUncommittedDocuments() {
                return isCommitted(document) ? new Document[0] : new Document[]{document};
            }
        };
    }

    public abstract Document getDocument(PsiFile file);
    public abstract PsiFile getPsiFile(Document document);
    public Document getCachedDocument(PsiFile file) { return getDocument(file); }
    public PsiFile getCachedPsiFile(Document document) { return getPsiFile(document); }
    public boolean isCommitted(Document document) { return getPsiFile(document) != null; }
    public abstract void commitDocument(Document document);
    public abstract Document[] getUncommittedDocuments();
    public boolean hasUncommitedDocuments() { return getUncommittedDocuments().length != 0; }
    public void commitAllDocuments() {
        for (Document document : getUncommittedDocuments()) commitDocument(document);
    }
}
