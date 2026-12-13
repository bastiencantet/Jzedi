package com.intellij.psi.impl.source.tree;

import com.intellij.psi.tree.IElementType;

public class CompositeElement extends TreeElement {
    public static final CompositeElement[] EMPTY_ARRAY = new CompositeElement[0];
    public CompositeElement(IElementType type) { super(type); }

    protected CompositeElement(IElementType type, CharSequence text) { super(type, text); }
}
