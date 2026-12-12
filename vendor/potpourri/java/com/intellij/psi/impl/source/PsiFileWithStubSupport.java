package com.intellij.psi.impl.source;

import com.intellij.psi.PsiFile;
import com.intellij.psi.stubs.StubTree;

public interface PsiFileWithStubSupport extends PsiFile {
    StubTree getStubTree();

    default StubbedSpine getStubbedSpine() {
        StubTree tree = getStubTree();
        if (tree == null) throw new UnsupportedOperationException("No stub spine is available for this PSI file");
        return tree.getSpine();
    }
}
