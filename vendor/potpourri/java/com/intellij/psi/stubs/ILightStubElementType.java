package com.intellij.psi.stubs;

import com.intellij.lang.Language;
import com.intellij.lang.LighterAST;
import com.intellij.lang.LighterASTNode;
import com.intellij.psi.PsiElement;

public abstract class ILightStubElementType<S extends StubElement<?>, P extends PsiElement>
        extends IStubElementType<S, P> {
    public ILightStubElementType(String name, Language language) { super(name, language); }

    public abstract S createStub(LighterAST tree, LighterASTNode node, StubElement<?> parent);

    public boolean shouldCreateStub(LighterAST tree, LighterASTNode node, StubElement<?> parent) {
        return node.getTokenType() == this;
    }
}
