package com.intellij.psi;

import com.intellij.psi.stubs.IStubElementType;
import com.intellij.psi.stubs.StubElement;
import com.intellij.psi.tree.IElementType;

/** PSI which may be represented by a stub. A tree-backed element can return no stub. */
public interface StubBasedPsiElement<S extends StubElement<?>> extends PsiElement {
    IStubElementType<?, ?> getElementType();

    default IElementType getIElementType() { return getElementType(); }

    S getStub();
}
