package com.intellij.execution.services;
import com.intellij.navigation.ItemPresentation;
import javax.swing.JComponent;

public interface ServiceViewDescriptor extends com.intellij.openapi.actionSystem.UiDataProvider {
    @Override default void uiDataSnapshot(com.intellij.openapi.actionSystem.DataSink sink) {}
    ItemPresentation getPresentation();
    default String getId() { return getPresentation().getPresentableText(); }
    default com.intellij.openapi.actionSystem.ActionGroup getToolbarActions() { return null; }
    default com.intellij.openapi.actionSystem.ActionGroup getPopupActions() { return getToolbarActions(); }
    default com.intellij.openapi.actionSystem.DataProvider getDataProvider() { return null; }
    default JComponent getContentComponent() { return null; }
    default boolean handleDoubleClick(java.awt.event.MouseEvent event) { return false; }
    default void onNodeSelected(java.util.List<?> selection) { onNodeSelected(); }
    default void onNodeSelected() {}
    default void onNodeUnselected() {}
}
