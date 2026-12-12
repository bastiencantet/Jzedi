package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;

/** Lets an element type construct its own PSI leaf from token text. */
public interface ILeafElementType {
    ASTNode createLeafNode(CharSequence leafText);
}
