package com.intellij.ide.structureView;

import com.intellij.ide.util.treeView.smartTree.TreeElement;
import com.intellij.pom.Navigatable;

public interface StructureViewTreeElement extends TreeElement, Navigatable {
    StructureViewTreeElement[] EMPTY_ARRAY = new StructureViewTreeElement[0];
    Object getValue();
}
