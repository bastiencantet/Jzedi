package com.intellij.lang.annotation;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.psi.PsiFile;

public abstract class ExternalAnnotator<I, R> implements PossiblyDumbAware {
    public I collectInformation(PsiFile file) { return null; }
    public I collectInformation(PsiFile file, Editor editor, boolean hasErrors) { return collectInformation(file); }
    public R doAnnotate(I collectedInfo) { return null; }
    public void apply(PsiFile file, R result, AnnotationHolder holder) {}
    public String getPairedBatchInspectionShortName() { return null; }
}
