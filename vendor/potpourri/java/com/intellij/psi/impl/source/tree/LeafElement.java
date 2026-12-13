package com.intellij.psi.impl.source.tree;

import com.intellij.lang.LighterASTTokenNode;
import com.intellij.psi.tree.IElementType;
import potpourri.Element;

public abstract class LeafElement extends TreeElement implements LighterASTTokenNode {
    protected LeafElement(IElementType type, CharSequence text) { super(type, text); }
    protected LeafElement(Element parent, IElementType type, int start, int end) { super(parent, type, start, end); }
    @Override public String getText() { return super.getText(); }
}
