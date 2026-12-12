package com.intellij.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.registry.Registry;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;

public abstract class ExpandableItemsHandlerFactory {
    // The SDK exposes an empty, disabled handler when no popup service is installed.
    // A shared instance must never retain a table or its plugin's class loader.
    private static final ExpandableItemsHandler<Object> UNAVAILABLE = new ExpandableItemsHandler<>() {
        @Override public void setEnabled(boolean enabled) {}
        @Override public boolean isEnabled() { return false; }
        @Override public Collection<Object> getExpandedItems() { return List.of(); }
    };

    @SuppressWarnings("unchecked")
    public static <T> ExpandableItemsHandler<T> install(JComponent component) {
        Objects.requireNonNull(component, "component");
        var application = ApplicationManager.getApplication();
        var factory = application == null || application.isDisposed() ? null
                : application.getServiceIfCreated(ExpandableItemsHandlerFactory.class);
        if (factory != null && Registry.is("ide.windowSystem.showListItemsPopup", true)) {
            var handler = factory.doInstall(component);
            if (handler != null) return (ExpandableItemsHandler<T>) handler;
        }
        return (ExpandableItemsHandler<T>) UNAVAILABLE;
    }

    protected abstract ExpandableItemsHandler<?> doInstall(JComponent component);
}
