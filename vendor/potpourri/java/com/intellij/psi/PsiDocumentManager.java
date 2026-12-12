package com.intellij.psi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.function.Supplier;

/** Provides the editor snapshot attached to this project in the owning worker. */
public abstract class PsiDocumentManager {
    private static final class Attachment {
        private volatile PsiDocumentManager manager;
        private Document document;
    }

    private final Project project;

    protected PsiDocumentManager(Project project) { this.project = project; }

    private static PsiDocumentManager current(Project project) {
        if (project == null || project.isDisposed()) return null;
        var attachment = ApplicationManager.projectServiceIfCreated(Attachment.class, project);
        var manager = attachment == null ? null : attachment.manager;
        return manager != null && manager.project == project ? manager : null;
    }

    public static PsiDocumentManager getInstance(Project project) {
        var current = current(project);
        if (current != null) return current;
        if (project == null || project.isDisposed()) throw new IllegalStateException("No PSI snapshot for this project");
        return project.getService(DiskManager.class);
    }

    public static void commitIfAttached(Project project) {
        var current = current(project);
        if (current != null) current.commitAllDocuments();
    }

    public static boolean hasUncommittedDocuments(Project project) {
        var current = current(project);
        return current != null && current.hasUncommitedDocuments();
    }

    static PsiFile findSnapshot(Project project, VirtualFile file) {
        var current = current(project);
        return current == null ? null : current.findFile(file);
    }

    PsiFile findFile(VirtualFile file) { return null; }

    public static void attach(Project project, Document document, Supplier<PsiFile> current, Runnable refresh) {
        var attachment = project.getService(Attachment.class);
        var manager = new PsiDocumentManager(project) {
            public Document getDocument(PsiFile key) {
                return key == current.get() ? document : potpourri.DiskSnapshot.document(key, project);
            }
            public PsiFile getPsiFile(Document key) {
                PsiFile file = current.get();
                return key == document ? (file.isValid() ? file : null) : potpourri.DiskSnapshot.file(key, project);
            }
            @Override PsiFile findFile(VirtualFile key) {
                PsiFile file = getPsiFile(document);
                return file != null && file.getVirtualFile() == key ? file : null;
            }
            public void commitDocument(Document key) {
                if (key != document) {
                    if (potpourri.DiskSnapshot.file(key, project) != null) return;
                    throw new IllegalArgumentException("Unknown document");
                }
                if (!isCommitted(document)) {
                    refresh.run();
                    var psi = PsiManager.getInstance(project);
                    psi.markModified();
                    psi.childrenChanged(current.get());
                }
            }
            public Document[] getUncommittedDocuments() {
                return isCommitted(document) ? new Document[0] : new Document[]{document};
            }
        };
        var psi = PsiManager.getInstance(project);
        synchronized (attachment) {
            attachment.document = document;
            attachment.manager = manager;
            psi.markModified();
        }
        psi.childrenChanged(current.get());
    }

    public static void detach(Project project, Document document) {
        var attachment = ApplicationManager.projectServiceIfCreated(Attachment.class, project);
        if (attachment == null) return;
        synchronized (attachment) {
            if (attachment.document == document) {
                attachment.manager = null;
                attachment.document = null;
                PsiManager.getInstance(project).markModified();
            }
        }
    }

    private static final class DiskManager extends PsiDocumentManager {
        private final Project project;

        private DiskManager(Project project) { super(project); this.project = project; }

        public Document getDocument(PsiFile file) { return potpourri.DiskSnapshot.document(file, project); }
        public PsiFile getPsiFile(Document document) { return potpourri.DiskSnapshot.file(document, project); }
        public void commitDocument(Document document) {
            if (getPsiFile(document) == null) throw new IllegalArgumentException("Unknown document");
        }
        public Document[] getUncommittedDocuments() { return new Document[0]; }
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
