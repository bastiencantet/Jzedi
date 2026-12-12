package com.intellij.psi;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.util.PsiModificationTracker;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** Prefer the attached editor, with bounded local snapshots for files in the project. */
public final class PsiManager {
    private final Project project;
    private final AtomicLong modificationCount = new AtomicLong();
    private final CopyOnWriteArrayList<PsiTreeChangeListener> listeners = new CopyOnWriteArrayList<>();
    private final PsiModificationTracker tracker = modificationCount::get;

    private PsiManager(Project project) { this.project = project; }

    public static PsiManager getInstance(Project project) {
        return project.getService(PsiManager.class);
    }

    public Project getProject() { return project; }
    public PsiModificationTracker getModificationTracker() { return tracker; }
    void markModified() { modificationCount.incrementAndGet(); }

    public void dropPsiCaches() {
        markModified();
    }

    public void addPsiTreeChangeListener(PsiTreeChangeListener listener, Disposable parent) {
        listeners.add(java.util.Objects.requireNonNull(listener));
        if (!Disposer.tryRegister(parent, () -> listeners.remove(listener))) {
            listeners.remove(listener);
            throw new IllegalStateException("Parent already disposed");
        }
    }

    void childrenChanged(PsiFile file) {
        if (project.isDisposed() || listeners.isEmpty()) return;
        var event = new PsiTreeChangeEvent(this, file);
        for (var listener : listeners) listener.childrenChanged(event);
    }

    public PsiFile findFile(VirtualFile file) {
        if (file == null) return null;
        PsiFile attached = PsiDocumentManager.findSnapshot(project, file);
        return attached == null ? potpourri.DiskSnapshot.read(project, file) : attached;
    }
}
