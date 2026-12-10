package com.intellij.ui;

import java.util.EventListener;

public interface CheckboxTreeListener extends EventListener {
    default void nodeStateWillChange(CheckedTreeNode node) {}
    default void nodeStateChanged(CheckedTreeNode node) {}
}
