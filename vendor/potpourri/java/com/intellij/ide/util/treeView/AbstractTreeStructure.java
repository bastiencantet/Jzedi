package com.intellij.ide.util.treeView;

public abstract class AbstractTreeStructure {
    public abstract Object getRootElement();
    public abstract Object[] getChildElements(Object element);
    public abstract Object getParentElement(Object element);
    public boolean isLeaf(Object element) { return getChildElements(element).length == 0; }
}
