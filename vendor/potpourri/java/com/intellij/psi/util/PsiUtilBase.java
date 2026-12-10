package com.intellij.psi.util;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.*;

public final class PsiUtilBase {
    private PsiUtilBase() {}
    public static PsiFile getPsiFileInEditor(Editor editor, Project project) {
        if (project == null || editor.getProject() != project || editor.isDisposed()) return null;
        return PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
    }
    public static Language getLanguageInEditor(Editor editor, Project project) {
        PsiFile file = getPsiFileInEditor(editor, project);
        return file == null ? null : file.getLanguage();
    }
}
