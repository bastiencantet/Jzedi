package com.intellij.psi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.function.Supplier;

/** Provides the editor snapshot attached to this project in the owning worker. */
public abstract class PsiDocumentManager {
    private static final class Attachment {
        private volatile PsiDocumentManager manager;
        private Document document;
    }

    private record CommittedPsi(PsiFile file, long stamp) {}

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
        else for (var document : LightPsiFiles.uncommitted(project, null)) LightPsiFiles.commit(project, document);
    }

    public static boolean hasUncommittedDocuments(Project project) {
        var current = current(project);
        return current != null ? current.hasUncommitedDocuments() : LightPsiFiles.uncommitted(project, null).length > 0;
    }

    static PsiFile findSnapshot(Project project, VirtualFile file) {
        var current = current(project);
        var editor = current == null ? null : current.findFile(file);
        if (editor != null) return editor;
        return LightPsiFiles.file(project, FileDocumentManagerImpl.registeredDocument(file), true);
    }

    public static void attachLightFile(Project project, Document document, VirtualFile file) {
        LightPsiFiles.attach(project, document, file);
    }

    public static void detachLightFile(Project project, Document document) {
        LightPsiFiles.detach(project, document);
    }

    static PsiDocumentManager snapshotOwner(PsiFile file) {
        var manager = current(file.getProject());
        return manager != null && manager.ownsSnapshot(file) ? manager : null;
    }

    boolean ownsSnapshot(PsiFile file) { return false; }
    PsiFile findFile(VirtualFile file) { return null; }

    public static void attach(Project project, Document document, Supplier<PsiFile> current, Runnable refresh) {
        var attachment = project.getService(Attachment.class);
        var manager = new PsiDocumentManager(project) {
            private volatile CommittedPsi committed = new CommittedPsi(current.get(), document.getModificationStamp());

            @Override boolean ownsSnapshot(PsiFile file) {
                var bound = current.get();
                if (file == bound || file == committed.file()) return true;
                var source = file.getVirtualFile();
                return source != null && bound != null && source == bound.getVirtualFile();
            }

            public Document getDocument(PsiFile key) {
                return key != null && key == getPsiFile(document) ? document : super.getDocument(key);
            }
            public PsiFile getPsiFile(Document key) {
                if (key != document) return super.getPsiFile(key);
                if (current(project) != this) return null;
                var state = committed;
                var file = state.file();
                return file != null && file == current.get() && file.isValid() && state.stamp() == document.getModificationStamp()
                        ? file : null;
            }
            @Override public PsiFile getCachedPsiFile(Document key) {
                return key == document ? getPsiFile(document) : super.getCachedPsiFile(key);
            }
            @Override PsiFile findFile(VirtualFile key) {
                PsiFile file = getPsiFile(document);
                return file != null && file.getVirtualFile() == key ? file : null;
            }
            public synchronized void commitDocument(Document key) {
                if (key != document) {
                    super.commitDocument(key);
                    return;
                }
                if (current(project) != this) throw new IllegalStateException("The PSI attachment was replaced");
                if (isCommitted(document)) return;
                PsiFile previous = committed.file();
                long stamp = document.getModificationStamp();
                refresh.run();
                PsiFile next = current.get();
                if (next == null || next == previous || !next.isValid()
                        || stamp != document.getModificationStamp() || current(project) != this) {
                    throw new IllegalStateException("Refresh did not produce new PSI for the current document");
                }
                committed = new CommittedPsi(next, stamp);
                var psi = PsiManager.getInstance(project);
                psi.markModified();
                psi.childrenChanged(next);
            }
            public Document[] getUncommittedDocuments() {
                return LightPsiFiles.uncommitted(project, isCommitted(document) ? null : document);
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
        private DiskManager(Project project) { super(project); }
    }

    public Document getDocument(PsiFile file) {
        var disk = potpourri.DiskSnapshot.document(file, project);
        return disk != null ? disk : LightPsiFiles.document(project, file);
    }
    public PsiFile getPsiFile(Document document) {
        var disk = potpourri.DiskSnapshot.file(document, project);
        return disk != null ? disk : LightPsiFiles.file(project, document, true);
    }
    public Document getCachedDocument(PsiFile file) { return getDocument(file); }

    /** A write target must be an open tab registered for exactly this project and revision. */
    public static Document writableLightDocument(PsiFile file) {
        if (file == null || !file.isValid() || file.isPhysical()
                || !(file.getVirtualFile() instanceof com.intellij.testFramework.LightVirtualFile source)
                || !source.isWritable()) return null;
        var document = LightPsiFiles.document(file.getProject(), file);
        return document instanceof com.intellij.openapi.editor.impl.PreviewDocument && document.isWritable()
                ? document : null;
    }

    public void doPostponedOperationsAndUnblockDocument(Document document) {
        com.intellij.lang.LightTreeEdit.flush(project, java.util.Objects.requireNonNull(document));
    }
    public PsiFile getCachedPsiFile(Document document) {
        var disk = potpourri.DiskSnapshot.file(document, project);
        return disk != null ? disk : LightPsiFiles.file(project, document, false);
    }
    public boolean isCommitted(Document document) { return getPsiFile(document) != null; }
    public void commitDocument(Document document) {
        doPostponedOperationsAndUnblockDocument(document);
        if (potpourri.DiskSnapshot.file(document, project) == null && !LightPsiFiles.commit(project, document))
            throw new IllegalArgumentException("Unknown document");
    }
    public Document[] getUncommittedDocuments() { return LightPsiFiles.uncommitted(project, null); }
    public boolean hasUncommitedDocuments() { return getUncommittedDocuments().length != 0; }
    public void commitAllDocuments() {
        for (Document document : getUncommittedDocuments()) commitDocument(document);
    }
}
