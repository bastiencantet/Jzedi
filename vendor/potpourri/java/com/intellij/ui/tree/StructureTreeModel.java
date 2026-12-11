package com.intellij.ui.tree;

import com.intellij.ide.util.treeView.AbstractTreeStructure;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.treeStructure.CachingSimpleNode;
import java.util.concurrent.CompletableFuture;
import javax.swing.SwingUtilities;
import javax.swing.event.EventListenerList;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

public final class StructureTreeModel<T extends AbstractTreeStructure> implements TreeModel, Disposable {
    private final T structure;
    private final EventListenerList listeners = new EventListenerList();
    private volatile boolean disposed;

    public StructureTreeModel(T structure, Disposable parent) {
        this.structure = structure;
        Disposer.register(parent, this);
    }

    @Override public Object getRoot() { return disposed ? null : structure.getRootElement(); }
    @Override public Object getChild(Object parent, int index) { return structure.getChildElements(parent)[index]; }
    @Override public int getChildCount(Object parent) {
        return disposed || parent == null ? 0 : structure.getChildElements(parent).length;
    }
    @Override public boolean isLeaf(Object node) { return disposed || node == null || structure.isLeaf(node); }
    @Override public void valueForPathChanged(TreePath path, Object value) {
        throw new UnsupportedOperationException("The tree structure cannot be edited directly");
    }
    @Override public int getIndexOfChild(Object parent, Object child) {
        if (disposed || parent == null) return -1;
        var items = structure.getChildElements(parent);
        for (int i = 0; i < items.length; i++) if (java.util.Objects.equals(items[i], child)) return i;
        return -1;
    }
    @Override public void addTreeModelListener(TreeModelListener listener) {
        if (!disposed) listeners.add(TreeModelListener.class, listener);
    }
    @Override public void removeTreeModelListener(TreeModelListener listener) {
        listeners.remove(TreeModelListener.class, listener);
    }

    public CompletableFuture<Void> invalidateAsync() {
        var completion = new CompletableFuture<Void>();
        Runnable invalidate = () -> {
            try {
                Object root = getRoot();
                if (root instanceof CachingSimpleNode cached) cached.cleanUpCache();
                if (root != null) {
                    var event = new TreeModelEvent(this, new Object[]{root});
                    for (var listener : listeners.getListeners(TreeModelListener.class))
                        listener.treeStructureChanged(event);
                }
                completion.complete(null);
            } catch (RuntimeException | LinkageError failure) {
                completion.completeExceptionally(failure);
            }
        };
        if (SwingUtilities.isEventDispatchThread()) invalidate.run();
        else ApplicationManager.getApplication().invokeLater(invalidate);
        return completion;
    }

    @Override public void dispose() {
        disposed = true;
        for (var listener : listeners.getListeners(TreeModelListener.class)) removeTreeModelListener(listener);
    }
}
