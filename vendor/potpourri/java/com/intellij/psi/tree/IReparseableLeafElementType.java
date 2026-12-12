package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;

/** Lets a language produce a detached replacement for one leaf. */
public interface IReparseableLeafElementType<T extends ASTNode> {
    /** Returns the replacement leaf, or null when the enclosing syntax must be reparsed. */
    T reparseLeaf(T leaf, CharSequence newText);
}
