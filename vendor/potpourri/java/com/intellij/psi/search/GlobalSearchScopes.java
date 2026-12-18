package com.intellij.psi.search;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;

public final class GlobalSearchScopes {
    private GlobalSearchScopes() {}
    public static GlobalSearchScope directoryScope(Project project, VirtualFile directory, boolean includeSubdirectories) {
        return GlobalSearchScopesCore.directoryScope(project, directory, includeSubdirectories);
    }
    public static GlobalSearchScope directoryScope(PsiDirectory directory, boolean includeSubdirectories) {
        return GlobalSearchScopesCore.directoryScope(directory, includeSubdirectories);
    }
    public static GlobalSearchScope directoriesScope(Project project, boolean includeSubdirectories, VirtualFile... directories) {
        return GlobalSearchScopesCore.directoriesScope(project, includeSubdirectories, directories);
    }
}
