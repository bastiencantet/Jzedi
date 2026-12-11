package com.intellij.ui.tree;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

/** Presents a tree model whose updates can be scheduled on the Swing event thread. */
public final class AsyncTreeModel implements TreeModel, Disposable {
    private final TreeModel delegate;
    private final List<TreeModelListener> listeners = new ArrayList<>();
    private boolean disposed;

    public AsyncTreeModel(TreeModel delegate, Disposable parent) {
        this.delegate = delegate;
        Disposer.register(parent, this);
    }

    @Override public Object getRoot() { return delegate.getRoot(); }
    @Override public Object getChild(Object parent, int index) { return delegate.getChild(parent, index); }
    @Override public int getChildCount(Object parent) { return delegate.getChildCount(parent); }
    @Override public boolean isLeaf(Object node) { return delegate.isLeaf(node); }
    @Override public int getIndexOfChild(Object parent, Object child) { return delegate.getIndexOfChild(parent, child); }
    @Override public void valueForPathChanged(TreePath path, Object value) { delegate.valueForPathChanged(path, value); }

    @Override public synchronized void addTreeModelListener(TreeModelListener listener) {
        if (disposed) return;
        listeners.add(listener);
        delegate.addTreeModelListener(listener);
    }

    @Override public synchronized void removeTreeModelListener(TreeModelListener listener) {
        if (listeners.remove(listener)) delegate.removeTreeModelListener(listener);
    }

    @Override public synchronized void dispose() {
        disposed = true;
        listeners.forEach(delegate::removeTreeModelListener);
        listeners.clear();
    }
}
