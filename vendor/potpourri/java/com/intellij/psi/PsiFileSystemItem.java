package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;
import javax.swing.Icon;

public interface PsiFileSystemItem extends PsiNamedElement, NavigatablePsiElement {
    VirtualFile getVirtualFile();
    @Override PsiFileSystemItem getParent();
    default boolean isDirectory() { return this instanceof PsiDirectory; }
    default boolean processChildren(com.intellij.psi.search.PsiElementProcessor<? super PsiFileSystemItem> processor) {
        for (var child : getChildren()) {
            if (child instanceof PsiFileSystemItem item && !processor.execute(item)) return false;
        }
        return true;
    }

    @Override default com.intellij.navigation.ItemPresentation getPresentation() { return this::getName; }

    @Override default boolean canNavigate() {
        var file = getVirtualFile();
        var project = getProject();
        return isValid() && file != null && file.isValid() && project != null && !project.isDisposed()
                && com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project)
                        instanceof com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
    }
    @Override default boolean canNavigateToSource() { return !isDirectory() && canNavigate(); }
    @Override default void navigate(boolean requestFocus) {
        if (!canNavigateToSource()) throw new UnsupportedOperationException("The file has no editor navigation target");
        new com.intellij.openapi.fileEditor.OpenFileDescriptor(getProject(), getVirtualFile()).navigate(requestFocus);
    }

    default Icon getIcon(int flags) {
        Icon provided = com.intellij.ide.IconProvider.findIcon(this, flags);
        if (provided != null) return provided;
        var file = getVirtualFile();
        return file == null ? null : file.getFileType().getIcon();
    }
}
