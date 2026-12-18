package com.intellij.lang;

import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;

public interface PairedBraceMatcher {
    BracePair[] getPairs();
    boolean isPairedBracesAllowedBeforeType(IElementType left, IElementType next);
    int getCodeConstructStart(PsiFile file, int openingOffset);
}
