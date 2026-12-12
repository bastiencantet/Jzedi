package com.intellij.psi;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.util.PsiModificationTracker;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** Prefer the attached editor, with bounded local snapshots for files in the project. */
public final class PsiManager {
    private final Project project;
    private final AtomicLong modificationCount = new AtomicLong();
    private final CopyOnWriteArrayList<ListenerRegistration> listeners = new CopyOnWriteArrayList<>();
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
        var registration = new ListenerRegistration(Objects.requireNonNull(listener));
        synchronized (registration) {
            if (!Disposer.tryRegister(parent, registration)) {
                throw new IllegalStateException("Parent already disposed");
            }
            listeners.add(registration);
        }
    }

    public void removePsiTreeChangeListener(PsiTreeChangeListener listener) {
        Objects.requireNonNull(listener);
        for (var registration : listeners) {
            if (registration.listener == listener) Disposer.dispose(registration);
        }
    }

    private final class ListenerRegistration implements Disposable {
        private volatile PsiTreeChangeListener listener;

        private ListenerRegistration(PsiTreeChangeListener listener) {
            this.listener = listener;
        }

        @Override public synchronized void dispose() {
            listener = null;
            listeners.remove(this);
        }

        void childrenChanged(PsiTreeChangeEvent event) {
            var target = listener;
            if (target != null) target.childrenChanged(event);
        }
    }

    void childrenChanged(PsiFile file) {
        if (project.isDisposed() || listeners.isEmpty()) return;
        var event = new PsiTreeChangeEvent(this, file);
        for (var registration : listeners) registration.childrenChanged(event);
    }

    public PsiFile findFile(VirtualFile file) {
        if (file == null) return null;
        PsiFile attached = PsiDocumentManager.findSnapshot(project, file);
        return attached == null ? potpourri.DiskSnapshot.read(project, file) : attached;
    }
}
