package com.intellij.ui.treeStructure;

import com.intellij.ide.projectView.PresentationData;
import com.intellij.openapi.project.Project;
import javax.swing.Icon;

public abstract class SimpleNode {
    public static final SimpleNode[] NO_CHILDREN = new SimpleNode[0];
    protected final Project myProject;
    private final SimpleNode parent;
    private final PresentationData presentation = new PresentationData();

    protected SimpleNode() { this(null, null); }
    protected SimpleNode(Project project) { this(project, null); }
    protected SimpleNode(SimpleNode parent) { this(parent == null ? null : parent.myProject, parent); }
    protected SimpleNode(Project project, SimpleNode parent) { this.myProject = project; this.parent = parent; }

    public SimpleNode getParent() { return parent; }
    public Project getProject() { return myProject; }
    public abstract SimpleNode[] getChildren();
    public String getName() {
        String text = presentation.getDisplayText();
        return text == null ? "" : text;
    }
    public PresentationData getPresentation() { return presentation; }
    public void setIcon(Icon icon) { presentation.setIcon(icon); }
    public boolean isAutoExpandNode() { return false; }
    public boolean isAlwaysLeaf() { return false; }
    public Object[] getEqualityObjects() { return new Object[]{this}; }
    @Override public String toString() { return getName(); }
}
