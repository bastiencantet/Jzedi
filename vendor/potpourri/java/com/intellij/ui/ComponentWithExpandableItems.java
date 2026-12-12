package com.intellij.ui;

public interface ComponentWithExpandableItems<T> {
    ExpandableItemsHandler<T> getExpandableItemsHandler();
    void setExpandableItemsEnabled(boolean enabled);
}
