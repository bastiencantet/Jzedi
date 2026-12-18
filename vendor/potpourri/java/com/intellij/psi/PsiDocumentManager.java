package com.intellij.psi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.progress.ProgressManager;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/** Provides the editor snapshot attached to this project in the owning worker. */
public abstract class PsiDocumentManager {
    private static final class Attachment {
        private volatile PsiDocumentManager manager;
        private PsiManager owner;
        private Document document;
    }

    private static final class CommittedPsi {
        final PsiFile file;
        final long stamp;
        final String text;
        private Document frozen;

        CommittedPsi(PsiFile file, Document document) {
            this.file = file;
            stamp = document.getModificationStamp();
            text = document.getText();
            if (stamp != document.getModificationStamp()) throw new IllegalStateException("The document changed while committing PSI");
        }

        synchronized Document document(Document live) {
            if (stamp == live.getModificationStamp()) return live;
            if (frozen == null) frozen = frozenDocument(text, stamp);
            return frozen;
        }
    }

    static Document frozenDocument(String text, long stamp) {
        return new com.intellij.openapi.editor.impl.DocumentImpl(text) {
            { setReadOnly(true); }
            @Override public long getModificationStamp() { return stamp; }
            @Override public void setReadOnly(boolean readOnly) {
                if (!readOnly) throw new UnsupportedOperationException("Committed document snapshots are read-only");
                super.setReadOnly(true);
            }
        };
    }

    private final Project project;
    private final IdentityHashMap<Document, List<Runnable>> onCommit = new IdentityHashMap<>();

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
        if (project != null && !project.isDisposed()) getInstance(project).commitAllDocuments();
    }

    public static boolean hasUncommittedDocuments(Project project) {
        var current = current(project);
        return current != null ? current.hasUncommitedDocuments() : LightPsiFiles.uncommitted(project, null).length > 0;
    }

    static PsiFile findSnapshot(Project project, VirtualFile file) { return findSnapshot(project, file, true); }

    static PsiFile findSnapshot(Project project, VirtualFile file, boolean create) {
        var current = current(project);
        var editor = current == null ? null : current.findFile(file);
        if (editor != null) return editor;
        return LightPsiFiles.file(project, FileDocumentManagerImpl.registeredDocument(file), create);
    }

    public static boolean ownsOpenFile(Project project, VirtualFile file) {
        var manager = current(project);
        return manager != null && manager.ownsVirtualFile(file) || LightPsiFiles.ownsOpenFile(project, file);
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
    boolean ownsVirtualFile(VirtualFile file) { return false; }

    public static void attach(Project project, Document document, Supplier<PsiFile> current, Runnable refresh) {
        var attachment = project.getService(Attachment.class);
        var manager = new PsiDocumentManager(project) {
            private volatile CommittedPsi committed = new CommittedPsi(current.get(), document);

            @Override boolean ownsSnapshot(PsiFile file) {
                var bound = current.get();
                if (file == bound || file == committed.file) return true;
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
                var file = state.file;
                return file != null && file == current.get() && file.isValid() && state.stamp == document.getModificationStamp()
                        ? file : null;
            }
            @Override public PsiFile getCachedPsiFile(Document key) {
                return key == document ? getPsiFile(document) : super.getCachedPsiFile(key);
            }
            @Override boolean ownsVirtualFile(VirtualFile key) {
                var file = committed.file;
                return file != null && key == file.getVirtualFile();
            }
            @Override public CharSequence getLastCommittedText(Document key) {
                return key == document && current(project) == this ? committed.text : super.getLastCommittedText(key);
            }
            @Override public long getLastCommittedStamp(Document key) {
                return key == document && current(project) == this ? committed.stamp : super.getLastCommittedStamp(key);
            }
            @Override public Document getLastCommittedDocument(PsiFile file) {
                var state = committed;
                return file == state.file && current(project) == this ? state.document(document) : super.getLastCommittedDocument(file);
            }
            @Override PsiFile findFile(VirtualFile key) {
                PsiFile file = getPsiFile(document);
                return file != null && file.getVirtualFile() == key ? file : null;
            }
            @Override public void commitDocument(Document key) {
                if (key != document) {
                    super.commitDocument(key);
                    return;
                }
                PsiFile next;
                synchronized (this) {
                    if (current(project) != this) throw new IllegalStateException("The PSI attachment was replaced");
                    if (isCommitted(document)) return;
                    PsiFile previous = committed.file;
                    long stamp = document.getModificationStamp();
                    refresh.run();
                    next = current.get();
                    if (next == null || next == previous || next.getProject() != project || !next.isValid()
                            || stamp != document.getModificationStamp() || current(project) != this) {
                        throw new IllegalStateException("Refresh did not produce new PSI for the current document");
                    }
                    committed = new CommittedPsi(next, document);
                }
                var psi = PsiManager.getInstance(project);
                psi.markModified();
                psi.childrenChanged(next);
                documentCommitted(document);
            }
            public Document[] getUncommittedDocuments() {
                boolean dirty = current(project) == this && getPsiFile(document) == null;
                return LightPsiFiles.uncommitted(project, dirty ? document : null);
            }
        };
        var psi = PsiManager.getInstance(project);
        synchronized (attachment) {
            attachment.document = document;
            attachment.owner = psi;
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
                // The project may already be disposed. Invalidate the original manager without a new lookup.
                if (attachment.owner != null) attachment.owner.markModified();
                attachment.owner = null;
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
    public boolean isCommitted(Document document) { return !isUncommited(document); }
    public boolean isUncommited(Document document) {
        for (var pending : getUncommittedDocuments()) if (pending == document) return true;
        return false;
    }

    public CharSequence getLastCommittedText(Document document) {
        var text = LightPsiFiles.committedText(project, document);
        return text == null ? document.getImmutableCharSequence() : text;
    }

    public long getLastCommittedStamp(Document document) {
        var stamp = LightPsiFiles.committedStamp(project, document);
        return stamp == null ? document.getModificationStamp() : stamp;
    }

    public Document getLastCommittedDocument(PsiFile file) {
        if (file == null || file.getProject() != project || project.isDisposed()) return null;
        var document = getCachedDocument(file);
        return document == null ? LightPsiFiles.committedDocument(project, file) : document;
    }

    public void performForCommittedDocument(Document document, Runnable action) {
        Objects.requireNonNull(action);
        synchronized (onCommit) {
            if (!isCommitted(document)) {
                onCommit.computeIfAbsent(document, ignored -> new ArrayList<>()).add(action);
                return;
            }
        }
        action.run();
    }

    final void documentCommitted(Document document) {
        List<Runnable> actions;
        synchronized (onCommit) { actions = onCommit.remove(document); }
        if (actions != null) for (var action : actions) action.run();
    }

    public void commitAndRunReadAction(Runnable action) {
        commitAllDocuments();
        ApplicationManager.getApplication().runReadAction(action);
    }

    public <T> T commitAndRunReadAction(Computable<T> action) {
        commitAllDocuments();
        return ApplicationManager.getApplication().runReadAction(action);
    }

    public boolean commitAllDocumentsUnderProgress() {
        ProgressManager.checkCanceled();
        commitAllDocuments();
        return !hasUncommitedDocuments();
    }
    public void commitDocument(Document document) {
        doPostponedOperationsAndUnblockDocument(document);
        if (potpourri.DiskSnapshot.file(document, project) == null && !LightPsiFiles.commit(project, document))
            throw new IllegalArgumentException("Unknown document");
        documentCommitted(document);
    }
    public Document[] getUncommittedDocuments() { return LightPsiFiles.uncommitted(project, null); }
    public boolean hasUncommitedDocuments() { return getUncommittedDocuments().length != 0; }
    public void commitAllDocuments() {
        for (Document document : getUncommittedDocuments()) commitDocument(document);
    }
}
