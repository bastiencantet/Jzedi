package com.intellij.ide.structureView;

import com.intellij.ide.util.treeView.smartTree.TreeModel;
import com.intellij.openapi.Disposable;

public interface StructureViewModel extends TreeModel, Disposable {
    Object getCurrentEditorElement();
    void addEditorPositionListener(FileEditorPositionListener listener);
    void removeEditorPositionListener(FileEditorPositionListener listener);
    void addModelListener(ModelListener listener);
    void removeModelListener(ModelListener listener);
    @Override StructureViewTreeElement getRoot();
    boolean shouldEnterElement(Object element);

    interface ElementInfoProvider extends StructureViewModel {
        boolean isAlwaysShowsPlus(StructureViewTreeElement element);
        boolean isAlwaysLeaf(StructureViewTreeElement element);
    }

    interface ExpandInfoProvider {
        boolean isAutoExpand(StructureViewTreeElement element);
        boolean isSmartExpand();
        default int getMinimumAutoExpandDepth() { return 0; }
    }
}
