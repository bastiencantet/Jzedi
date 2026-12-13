package com.intellij.psi.stubs;

import com.intellij.psi.PsiNamedElement;

public interface NamedStub<T extends PsiNamedElement> extends StubElement<T> {
    String getName();
}
