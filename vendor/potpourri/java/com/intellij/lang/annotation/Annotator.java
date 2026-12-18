package com.intellij.lang.annotation;

import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.psi.PsiElement;

public interface Annotator extends PossiblyDumbAware {
    void annotate(PsiElement element, AnnotationHolder holder);
}
