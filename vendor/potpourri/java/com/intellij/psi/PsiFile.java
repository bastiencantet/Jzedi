package com.intellij.psi;

public interface PsiFile extends PsiNamedElement {
    String getName();
    default PsiManager getManager() {
        var project = getProject();
        return project == null || project.isDisposed() ? null : PsiManager.getInstance(project);
    }
    default com.intellij.openapi.vfs.VirtualFile getVirtualFile() { return null; }
    default PsiFile getOriginalFile() { return this; }
    default FileViewProvider getViewProvider() {
        return language -> isValid() && language == getLanguage() ? this : null;
    }
}
