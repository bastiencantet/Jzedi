package com.intellij.execution.services;
import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.util.Key;
import com.intellij.pom.Navigatable;
import java.util.Objects;
import javax.swing.JComponent;

public interface ServiceViewDescriptor extends com.intellij.openapi.actionSystem.UiDataProvider {
    Key<Boolean> ACTION_HOLDER_KEY = Key.create("ServiceViewActionHolderContentComponent");

    @Override default void uiDataSnapshot(com.intellij.openapi.actionSystem.DataSink sink) {}
    ItemPresentation getPresentation();
    default String getId() { return getPresentation().getPresentableText(); }
    default com.intellij.openapi.actionSystem.ActionGroup getToolbarActions() { return null; }
    default com.intellij.openapi.actionSystem.ActionGroup getPopupActions() { return getToolbarActions(); }
    default com.intellij.openapi.actionSystem.DataProvider getDataProvider() { return null; }
    default JComponent getContentComponent() { return null; }
    default boolean isContentPartVisible() { return true; }
    default ItemPresentation getContentPresentation() { return getPresentation(); }
    default ItemPresentation getCustomPresentation(ServiceViewOptions options, ServiceViewItemState state) {
        Objects.requireNonNull(options);
        Objects.requireNonNull(state);
        return getPresentation();
    }
    default Object getPresentationTag(Object fragment) { return null; }
    default Navigatable getNavigatable() { return null; }
    default Runnable getRemover() { return null; }
    default boolean isVisible() { return true; }

    default boolean handleDoubleClick(java.awt.event.MouseEvent event) {
        Objects.requireNonNull(event);
        var target = getNavigatable();
        if (target == null) return false;
        // A navigatable service handles the click even if its source is currently unavailable.
        if (target.canNavigateToSource() || target.canNavigate()) target.navigate(false);
        return true;
    }

    default void onNodeSelected(java.util.List<?> selection) { onNodeSelected(); }
    default void onNodeSelected() {}
    default void onNodeUnselected() {}
}
