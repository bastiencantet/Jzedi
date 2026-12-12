package com.intellij.psi.impl.source;

import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;

public interface StubbedSpine {
    int getStubCount();
    PsiElement getStubPsi(int index);
    IElementType getStubType(int index);
}
