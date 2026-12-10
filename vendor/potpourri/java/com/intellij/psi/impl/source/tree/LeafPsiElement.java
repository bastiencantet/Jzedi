package com.intellij.psi.impl.source.tree;

import com.intellij.psi.tree.IElementType;
import potpourri.Element;

public abstract class LeafPsiElement extends Element {
    protected LeafPsiElement(Element parent, IElementType type, int start, int end) {
        super(parent, type, start, end);
    }
}
