package com.intellij.ui.treeStructure;

import com.intellij.ide.util.treeView.AbstractTreeStructure;

public abstract class SimpleTreeStructure extends AbstractTreeStructure {
    @Override public Object[] getChildElements(Object element) { return ((SimpleNode)element).getChildren(); }
    @Override public Object getParentElement(Object element) { return ((SimpleNode)element).getParent(); }
}
