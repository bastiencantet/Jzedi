package com.intellij.psi;

public interface PsiFile extends PsiFileSystemItem {
    String getName();
    default char[] textToCharArray() { return getText().toCharArray(); }
    default PsiManager getManager() {
        var project = getProject();
        return project == null || project.isDisposed() ? null : PsiManager.getInstance(project);
    }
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
    default FileViewProvider getViewProvider() {
        return new SnapshotFileViewProvider(this);
    }
}
