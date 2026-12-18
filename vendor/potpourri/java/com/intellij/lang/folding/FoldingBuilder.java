package com.intellij.lang.folding;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.PossiblyDumbAware;

public interface FoldingBuilder extends PossiblyDumbAware {
    FoldingDescriptor[] buildFoldRegions(ASTNode root, Document document);
    String getPlaceholderText(ASTNode node);
    boolean isCollapsedByDefault(ASTNode node);
    default boolean isCollapsedByDefault(FoldingDescriptor descriptor) {
        var override = descriptor.isCollapsedByDefault();
        return override == null ? isCollapsedByDefault(descriptor.getElement()) : override;
    }
    default boolean keepExpandedOnFirstCollapseAll(ASTNode node) { return false; }
    default boolean keepExpandedOnFirstCollapseAll(FoldingDescriptor descriptor) {
        return keepExpandedOnFirstCollapseAll(descriptor.getElement());
    }
}
