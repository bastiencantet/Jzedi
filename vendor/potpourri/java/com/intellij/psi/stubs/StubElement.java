package com.intellij.psi.stubs;

import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import com.intellij.util.ArrayFactory;

import java.util.List;

public interface StubElement<T extends PsiElement> extends Stub {
    @Override IStubElementType<?, ?> getStubType();
    IElementType getElementType();
    @Override StubElement<?> getParentStub();
    @Override List<StubElement<?>> getChildrenStubs();
    PsiFileStub<?> getContainingFileStub();
    T getPsi();

    <P extends PsiElement, S extends StubElement<P>> S findChildStubByType(IStubElementType<S, P> type);

    default StubElement<? extends PsiElement> findChildStubByElementType(IElementType type) {
        for (StubElement<?> child : getChildrenStubs()) {
            if (child.getElementType() == type) return child;
        }
        return null;
    }

    <E extends PsiElement> E[] getChildrenByType(IElementType type, E[] empty);
    <E extends PsiElement> E[] getChildrenByType(TokenSet types, E[] empty);
    <E extends PsiElement> E[] getChildrenByType(IElementType type, ArrayFactory<? extends E> factory);
    <E extends PsiElement> E[] getChildrenByType(TokenSet types, ArrayFactory<? extends E> factory);
    <E extends PsiElement> E getParentStubOfType(Class<E> type);
}
