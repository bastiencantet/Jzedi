package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;
import java.util.Arrays;

/** A project-owned view of an accessible directory. */
public interface PsiDirectory extends PsiFileSystemItem {
    PsiDirectory[] EMPTY_ARRAY = new PsiDirectory[0];

    @Override VirtualFile getVirtualFile();
    @Override PsiDirectory getParent();
    default PsiDirectory getParentDirectory() { return getParent(); }
    default PsiDirectory[] getSubdirectories() {
        return Arrays.stream(getChildren()).filter(PsiDirectory.class::isInstance).map(PsiDirectory.class::cast)
                .toArray(PsiDirectory[]::new);
    }
    default PsiFile[] getFiles() {
        return Arrays.stream(getChildren()).filter(PsiFile.class::isInstance).map(PsiFile.class::cast)
                .toArray(PsiFile[]::new);
    }
    default PsiFile[] getFiles(com.intellij.psi.search.GlobalSearchScope scope) {
        return Arrays.stream(getFiles()).filter(file -> file.getVirtualFile() != null && scope.contains(file.getVirtualFile()))
                .toArray(PsiFile[]::new);
    }
    default PsiDirectory findSubdirectory(String name) {
        return getManager().findDirectory(getVirtualFile().findChild(name));
    }
    default PsiFile findFile(String name) { return getManager().findFile(getVirtualFile().findChild(name)); }
}
