package com.intellij.lang;

import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.CharTable;

public interface LighterLazyParseableNode extends LighterASTNode {
    PsiFile getContainingFile();
    CharTable getCharTable();
    CharSequence getText();
    boolean accept(Visitor visitor);

    @FunctionalInterface
    interface Visitor {
        boolean visit(IElementType type);
    }
}
