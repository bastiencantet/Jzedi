package com.intellij.ui;

import javax.swing.tree.DefaultMutableTreeNode;

public class CheckedTreeNode extends DefaultMutableTreeNode {
    private boolean checked;
    private boolean enabled = true;

    public CheckedTreeNode() {}
    public CheckedTreeNode(Object value) { super(value); }

    public boolean isChecked() { return checked; }
    public void setChecked(boolean value) { checked = value; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean value) { enabled = value; }
}
