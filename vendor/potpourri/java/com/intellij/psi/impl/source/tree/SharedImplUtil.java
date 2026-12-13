package com.intellij.psi.impl.source.tree;

import com.intellij.lang.ASTNode;
import com.intellij.lang.FileASTNode;
import com.intellij.psi.PsiFile;

public final class SharedImplUtil {
    private SharedImplUtil() {}

    /** Returns the PSI associated with this tree's outermost file node without expanding the tree. */
    public static PsiFile getContainingFile(ASTNode node) {
        if (node == null) throw new IllegalArgumentException("Expected a syntax node");
        ASTNode root = node;
        for (ASTNode parent = root.getTreeParent(); parent != null; parent = root.getTreeParent()) {
            root = parent;
        }
        if (!(root instanceof FileASTNode fileNode)) return null;
        var psi = fileNode.getPsi();
        if (psi == null) return null;
        if (psi instanceof PsiFile file) return file;
        throw new AssertionError("File AST node has non-file PSI");
    }
}
