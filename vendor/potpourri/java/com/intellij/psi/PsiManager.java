package com.intellij.psi;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

/** Project service for looking up the current editor PSI by virtual file identity. */
public final class PsiManager {
    private final Project project;

    private PsiManager(Project project) { this.project = project; }

    public static PsiManager getInstance(Project project) {
        return project.getService(PsiManager.class);
    }

    public PsiFile findFile(VirtualFile file) {
        return file == null ? null : PsiDocumentManager.findSnapshot(project, file);
    }
}
