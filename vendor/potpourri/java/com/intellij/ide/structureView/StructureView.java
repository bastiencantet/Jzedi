package com.intellij.ide.structureView;

import com.intellij.openapi.Disposable;
import javax.swing.JComponent;

public interface StructureView extends Disposable {
    boolean navigateToSelectedElement(boolean requestFocus);
    JComponent getComponent();
    void centerSelectedRow();
    void restoreState();
    void storeState();
    default void disableStoreState() {}
    StructureViewModel getTreeModel();
}
