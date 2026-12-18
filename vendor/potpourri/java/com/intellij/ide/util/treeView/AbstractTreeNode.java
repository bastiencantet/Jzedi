package com.intellij.ide.util.treeView;

import com.intellij.openapi.project.Project;
import java.util.Collection;

public abstract class AbstractTreeNode<T> {
    private final Project project;
    private T value;

    protected AbstractTreeNode(Project project, T value) {
        this.project = project;
        this.value = value;
    }

    public Project getProject() { return project; }
    public T getValue() { return value; }
    public void setValue(T value) { this.value = value; }
    public abstract Collection<? extends AbstractTreeNode<?>> getChildren();
}
