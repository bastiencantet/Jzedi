package com.intellij.psi;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.util.PsiModificationTracker;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** Prefer the attached editor, with bounded local snapshots for files in the project. */
public abstract class PsiManager extends UserDataHolderBase {
    private final WeakHashMap<VirtualFile, WeakReference<PsiDirectory>> directories = new WeakHashMap<>();
    private final AtomicLong modificationCount = new AtomicLong();
    private final CopyOnWriteArrayList<ListenerRegistration> listeners = new CopyOnWriteArrayList<>();
    private final PsiModificationTracker tracker = modificationCount::get;

    private static final class ProjectPsiManager extends PsiManager {
        private final Project project;
        private ProjectPsiManager(Project project) { this.project = project; }
        @Override public Project getProject() { return project; }
    }

    public static PsiManager getInstance(Project project) {
        Objects.requireNonNull(project);
        if (project.isDisposed()) throw new IllegalStateException("The PSI project is disposed");
        return project.getService(ProjectPsiManager.class);
    }

    public abstract Project getProject();
    public boolean isDisposed() { return getProject().isDisposed(); }

    public boolean areElementsEquivalent(PsiElement left, PsiElement right) {
        if (left == right) return true;
        return left != null && right != null && left.getProject() == getProject() && right.getProject() == getProject()
                && (left.equals(right) || left.isEquivalentTo(right) || right.isEquivalentTo(left));
    }

    public boolean isInProject(PsiElement element) {
        if (element == null || !element.isValid() || element.getProject() != getProject() || isDisposed()) return false;
        var file = element instanceof PsiFileSystemItem item ? item.getVirtualFile() : com.intellij.psi.util.PsiUtilCore.getVirtualFile(element);
        return com.intellij.openapi.roots.ProjectFileIndex.getInstance(getProject()).isInContent(file);
    }

    public FileViewProvider findViewProvider(VirtualFile file) {
        var psi = findFile(file);
        return psi == null ? null : psi.getViewProvider();
    }

    public FileViewProvider findCachedViewProvider(VirtualFile file) {
        if (file == null || isDisposed()) return null;
        var psi = PsiDocumentManager.findSnapshot(getProject(), file, false);
        return psi == null ? null : psi.getViewProvider();
    }

    public PsiDirectory findDirectory(VirtualFile file) {
        if (!potpourri.DiskSnapshot.permitsDirectory(getProject(), file)) return null;
        synchronized (directories) {
            var reference = directories.get(file);
            var directory = reference == null ? null : reference.get();
            if (directory != null) return directory;
            directory = new PsiDirectoryView(this, file);
            directories.put(file, new WeakReference<>(directory));
            return directory;
        }
    }

    public void notifySubtreeChanged(PsiFile file) {
        if (file == null || !file.isValid() || file.getProject() != getProject() || isDisposed())
            throw new IllegalArgumentException("Expected a live file from this PSI project");
        markModified();
        childrenChanged(file);
    }
    public PsiModificationTracker getModificationTracker() { return tracker; }
    void markModified() {
        modificationCount.incrementAndGet();
        if (!isDisposed()) getProject().getMessageBus().syncPublisher(PsiModificationTracker.TOPIC).modificationCountChanged();
    }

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
        if (isDisposed() || listeners.isEmpty()) return;
        var event = new PsiTreeChangeEvent(this, file);
        for (var registration : listeners) registration.childrenChanged(event);
    }

    public PsiFile findFile(VirtualFile file) {
        if (file == null || isDisposed() || !file.isValid() || file.isDirectory()) return null;
        var project = getProject();
        PsiFile attached = PsiDocumentManager.findSnapshot(project, file);
        return attached != null || PsiDocumentManager.ownsOpenFile(project, file) ? attached
                : potpourri.DiskSnapshot.read(project, file);
    }
}
