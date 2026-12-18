package com.intellij.psi;

public interface PsiFile extends PsiFileSystemItem {
    PsiFile[] EMPTY_ARRAY = new PsiFile[0];

    String getName();
    @Override default PsiFile getContainingFile() { return this; }
    @Override default PsiDirectory getParent() { return getContainingDirectory(); }
    @Override default PsiElement getContext() { return null; }
    default PsiDirectory getContainingDirectory() {
        var file = getVirtualFile();
        var manager = getManager();
        return file == null || manager == null || !isValid() ? null : manager.findDirectory(file.getParent());
    }
    @Override com.intellij.lang.FileASTNode getNode();
    default com.intellij.psi.tree.IFileElementType getFileElementType() {
        return getNode() == null ? null : (com.intellij.psi.tree.IFileElementType) getNode().getElementType();
    }
    default PsiFile[] getPsiRoots() { return getViewProvider().getAllFiles().toArray(EMPTY_ARRAY); }
    default void subtreeChanged() {
        var manager = getManager();
        if (manager != null) manager.notifySubtreeChanged(this);
    }
    default void clearCaches() {}

    default char[] textToCharArray() { return getText().toCharArray(); }
    default com.intellij.openapi.vfs.VirtualFile getVirtualFile() { return null; }
    default long getModificationStamp() {
        var manager = getManager();
        if (manager != null) return manager.getModificationTracker().getModificationCount();
        var file = getVirtualFile();
        return file == null ? 0 : file.getModificationStamp();
    }
    default boolean isPhysical() {
        var file = getVirtualFile();
        return file != null && file.isValid() && file.isInLocalFileSystem();
    }
    default com.intellij.openapi.fileTypes.FileType getFileType() {
        var file = getVirtualFile();
        return file == null ? com.intellij.openapi.fileTypes.FileTypeManager.getInstance().getFileTypeByFileName(getName())
                : file.getFileType();
    }
    @Override default PsiElement getOriginalElement() { return getOriginalFile(); }
    default PsiFile getOriginalFile() { return this; }
    default com.intellij.openapi.editor.Document getFileDocument() {
        var document = getViewProvider().getDocument();
        if (document == null) {
            throw new UnsupportedOperationException("No document is available for file " + getClass()
                    + "; virtualFile: " + getVirtualFile());
        }
        return document;
    }

    default FileViewProvider getViewProvider() {
        var provider = getUserData(SnapshotFileViewProvider.KEY);
        if (provider != null) return provider;
        synchronized (this) {
            provider = getUserData(SnapshotFileViewProvider.KEY);
            if (provider == null) {
                provider = new SnapshotFileViewProvider(this);
                putUserData(SnapshotFileViewProvider.KEY, provider);
            }
            return provider;
        }
    }
}
