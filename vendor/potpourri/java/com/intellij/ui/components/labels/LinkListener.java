package com.intellij.ui.components.labels;

@FunctionalInterface
public interface LinkListener<T> {
    void linkSelected(LinkLabel<T> source, T data);
}
