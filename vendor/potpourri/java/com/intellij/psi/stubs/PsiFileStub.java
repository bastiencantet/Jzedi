package com.intellij.psi.stubs;

import com.intellij.openapi.util.UserDataHolder;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.StubFileElementType;

public interface PsiFileStub<T extends PsiFile> extends StubElement<T>, UserDataHolder {
    PsiFileStub<?>[] EMPTY_ARRAY = new PsiFileStub<?>[0];
    StubFileElementType<?> getType();
    default IElementType getFileElementType() { return getType(); }
    String getInvalidationReason();
}
