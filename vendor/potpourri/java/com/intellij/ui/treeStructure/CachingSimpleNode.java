package com.intellij.ui.treeStructure;

public abstract class CachingSimpleNode extends SimpleNode {
    private SimpleNode[] children;

    protected CachingSimpleNode(SimpleNode parent) { super(parent); }

    protected abstract SimpleNode[] buildChildren();

    @Override public synchronized SimpleNode[] getChildren() {
        if (children == null) children = buildChildren();
        return children.clone();
    }

    public synchronized void cleanUpCache() {
        var previous = children;
        children = null;
        if (previous != null) {
            for (var child : previous)
                if (child instanceof CachingSimpleNode cached) cached.cleanUpCache();
        }
    }
}
