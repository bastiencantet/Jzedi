package com.intellij.psi;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Segment;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

public abstract class SmartPointerManager {
    private static final class ProjectPointers extends SmartPointerManager {
        private final Project project;
        private ProjectPointers(Project project) { this.project = project; }
        @Override public <E extends PsiElement> SmartPsiElementPointer<E> createSmartPsiElementPointer(E element) {
            var file = element instanceof PsiFile root ? root : element.getContainingFile();
            return createSmartPsiElementPointer(element, file);
        }
        @Override public <E extends PsiElement> SmartPsiElementPointer<E> createSmartPsiElementPointer(E element, PsiFile file) {
            if (element.getProject() != project || file != null && (file.getProject() != project
                    || (element != file && element.getContainingFile() != file)))
                throw new IllegalArgumentException("The smart pointer anchor belongs to a different file or project");
            return new SnapshotPointer<>(project, element, file);
        }
        @Override public void removePointer(SmartPsiElementPointer<?> pointer) {
            if (pointer instanceof SnapshotPointer<?> snapshot && snapshot.project == project) snapshot.remove();
        }
    }

    private static final class SnapshotPointer<E extends PsiElement> implements SmartPsiElementPointer<E> {
        private final Project project;
        private volatile E anchor;
        private volatile PsiFile file;
        private volatile Document document;
        private final Long revision;

        SnapshotPointer(Project project, E anchor, PsiFile file) {
            if (!anchor.isValid() || project.isDisposed()) throw new IllegalStateException("The smart pointer anchor is stale");
            this.project = project;
            this.anchor = anchor;
            this.file = file;
            document = file == null ? null : PsiDocumentManager.getInstance(project).getCachedDocument(file);
            revision = stamp(document);
        }

        private static Long stamp(Document document) {
            if (document == null) return null;
            try { return document.getModificationStamp(); }
            catch (UnsupportedOperationException ignored) { return null; }
        }

        @Override public E getElement() {
            var element = anchor;
            return element != null && !project.isDisposed() && element.isValid()
                    && (revision == null || revision.equals(stamp(document))) ? element : null;
        }
        @Override public PsiFile getContainingFile() { return getElement() == null ? null : file; }
        @Override public Project getProject() { return project; }
        @Override public VirtualFile getVirtualFile() {
            var root = getContainingFile();
            return root == null ? null : root.getVirtualFile();
        }
        @Override public Segment getRange() { return getPsiRange(); }
        @Override public Segment getPsiRange() {
            var element = getElement();
            return element == null ? null : element.getTextRange();
        }
        void remove() { anchor = null; file = null; document = null; }
    }

    public static SmartPointerManager getInstance(Project project) {
        Objects.requireNonNull(project);
        if (project.isDisposed()) throw new IllegalStateException("The smart pointer project is disposed");
        return project.getService(ProjectPointers.class);
    }
    public static <E extends PsiElement> SmartPsiElementPointer<E> createPointer(E element) {
        return getInstance(element.getProject()).createSmartPsiElementPointer(element);
    }
    public abstract <E extends PsiElement> SmartPsiElementPointer<E> createSmartPsiElementPointer(E element);
    public abstract <E extends PsiElement> SmartPsiElementPointer<E> createSmartPsiElementPointer(E element, PsiFile file);
    public <E extends PsiElement> SmartPsiElementPointer<E> createLazyPointer(E element) { return createSmartPsiElementPointer(element); }
    public boolean pointToTheSameElement(SmartPsiElementPointer<?> first, SmartPsiElementPointer<?> second) {
        if (first == second) return true;
        var element = first.getElement();
        return element != null && element == second.getElement();
    }
    public abstract void removePointer(SmartPsiElementPointer<?> pointer);
}
