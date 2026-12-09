package com.intellij.psi;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;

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

    public static void attach(Project project, Document document, PsiFile file) {
        instance = new PsiDocumentManager(project) {
            public Document getDocument(PsiFile key) { return key == file ? document : null; }
            public PsiFile getPsiFile(Document key) {
                return key == document && file.isValid() ? file : null;
            }
        };
    }

    public abstract Document getDocument(PsiFile file);
    public abstract PsiFile getPsiFile(Document document);
    public Document getCachedDocument(PsiFile file) { return getDocument(file); }
    public PsiFile getCachedPsiFile(Document document) { return getPsiFile(document); }
    public boolean isCommitted(Document document) { return getPsiFile(document) != null; }
    public void commitDocument(Document document) {
        if (!isCommitted(document))
            throw new UnsupportedOperationException("Reparsing requires a new editor snapshot");
    }
}
