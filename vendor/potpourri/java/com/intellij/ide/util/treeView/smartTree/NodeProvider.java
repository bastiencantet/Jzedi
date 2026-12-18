package com.intellij.ide.util.treeView.smartTree;

import com.intellij.openapi.project.PossiblyDumbAware;
import java.util.Collection;

public interface NodeProvider<T extends TreeElement> extends TreeAction, PossiblyDumbAware {
    Collection<T> provideNodes(TreeElement parent);
}
