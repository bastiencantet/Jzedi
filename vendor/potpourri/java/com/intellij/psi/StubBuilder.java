package com.intellij.psi;

import com.intellij.lang.ASTNode;
import com.intellij.psi.stubs.StubElement;

public interface StubBuilder {
    StubElement<?> buildStubTree(PsiFile file);
    boolean skipChildProcessingWhenBuildingStubs(ASTNode parent, ASTNode child);
}
