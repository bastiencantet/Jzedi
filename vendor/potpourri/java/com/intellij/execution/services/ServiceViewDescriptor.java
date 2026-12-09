package com.intellij.execution.services;
import com.intellij.navigation.ItemPresentation;
import javax.swing.JComponent;

public interface ServiceViewDescriptor {
    ItemPresentation getPresentation();
    default String getId() { return getPresentation().getPresentableText(); }
    default JComponent getContentComponent() { return null; }
    default boolean handleDoubleClick(java.awt.event.MouseEvent event) { return false; }
    default void onNodeSelected() {}
    default void onNodeUnselected() {}
}
