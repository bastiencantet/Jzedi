package com.intellij.ide.util.treeView.smartTree;

import com.intellij.navigation.ItemPresentation;

public interface TreeElement {
    TreeElement[] EMPTY_ARRAY = new TreeElement[0];
    ItemPresentation getPresentation();
    TreeElement[] getChildren();
}
