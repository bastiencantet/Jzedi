package com.intellij.psi.impl.source.tree;

import com.intellij.navigation.ItemPresentation;
import com.intellij.psi.NavigatablePsiElement;
import com.intellij.psi.tree.IElementType;

public abstract class CompositePsiElement extends CompositeElement implements NavigatablePsiElement {
    protected CompositePsiElement(IElementType type) { super(type); }
    @Override public String getName() { return null; }
    @Override public ItemPresentation getPresentation() { return null; }
}
