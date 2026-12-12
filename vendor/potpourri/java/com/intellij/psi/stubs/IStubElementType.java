package com.intellij.psi.stubs;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;

public abstract class IStubElementType<S extends StubElement<?>, P extends PsiElement>
        extends IElementType implements StubSerializer<S> {
    public IStubElementType(String name, Language language) { super(name, language); }

    public abstract P createPsi(S stub);
    public abstract S createStub(P psi, StubElement<? extends PsiElement> parent);

    public boolean shouldCreateStub(ASTNode node) { return node.getElementType() == this; }

    @SuppressWarnings("unchecked")
    final StubElement<?> createFromPsi(PsiElement psi, StubElement<?> parent) {
        return createStub((P) psi, parent);
    }

    @SuppressWarnings("unchecked")
    final PsiElement createFromStub(StubElement<?> stub) {
        return createPsi((S) stub);
    }
}
