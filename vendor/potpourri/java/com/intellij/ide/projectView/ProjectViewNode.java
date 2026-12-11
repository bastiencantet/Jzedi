package com.intellij.ide.projectView;

import com.intellij.openapi.vfs.VirtualFile;

public abstract class ProjectViewNode<T> {
    private final T value;

    protected ProjectViewNode(T value) { this.value = value; }
    public T getValue() { return value; }
    public abstract VirtualFile getVirtualFile();
}
