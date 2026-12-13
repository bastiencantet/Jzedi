package com.intellij.psi.impl.source.tree;

import com.intellij.navigation.ItemPresentation;
import com.intellij.navigation.NavigationItem;
import com.intellij.psi.tree.IElementType;
import potpourri.Element;

public class LeafPsiElement extends LeafElement implements NavigationItem {
    protected LeafPsiElement(Element parent, IElementType type, int start, int end) {
        super(parent, type, start, end);
    }

    public LeafPsiElement(IElementType type, CharSequence text) { super(type, text); }
    @Override public String getName() { return null; }
    @Override public ItemPresentation getPresentation() { return null; }
}
