package com.intellij.lang.folding;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;

public abstract class FoldingBuilderEx implements FoldingBuilder {
    public abstract FoldingDescriptor[] buildFoldRegions(PsiElement root, Document document, boolean quick);
    @Override public FoldingDescriptor[] buildFoldRegions(ASTNode root, Document document) {
        return buildFoldRegions(root.getPsi(), document, false);
    }
    public String getPlaceholderText(ASTNode node, TextRange range) { return getPlaceholderText(node); }
    @Override public abstract boolean isCollapsedByDefault(ASTNode node);
}
