package com.intellij.psi;

import com.intellij.model.Pointer;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Segment;
import com.intellij.openapi.vfs.VirtualFile;

public interface SmartPsiElementPointer<E extends PsiElement> extends Pointer<E> {
    E getElement();
    @Override default E dereference() { return getElement(); }
    PsiFile getContainingFile();
    Project getProject();
    VirtualFile getVirtualFile();
    Segment getRange();
    Segment getPsiRange();
}
