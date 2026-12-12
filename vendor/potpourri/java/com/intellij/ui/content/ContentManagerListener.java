package com.intellij.ui.content;

import java.util.EventListener;

public interface ContentManagerListener extends EventListener {
    default void contentAdded(ContentManagerEvent event) {}
    default void contentRemoved(ContentManagerEvent event) {}
    default void contentRemoveQuery(ContentManagerEvent event) {}
    default void selectionChanged(ContentManagerEvent event) {}
}
