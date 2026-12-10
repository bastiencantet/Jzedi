package com.intellij.ui;

import com.intellij.ui.treeStructure.Tree;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

public abstract class FilteringTree<N extends DefaultMutableTreeNode, T> {
    private final Tree tree;
    private final N root;
    private final FilteredModel model;
    private SearchTextField search;
    private int remaining = 4096;

    public FilteringTree(Tree tree, N root) {
        this.tree = tree;
        this.root = root;
        if (root.getChildCount() == 0) populate(root, value(root), 0);
        model = new FilteredModel(root);
        tree.setModel(model);
    }

    @SuppressWarnings("unchecked")
    private T value(DefaultMutableTreeNode node) { return (T) node.getUserObject(); }

    public Tree getTree() { return tree; }
    public N getRoot() { return root; }
    protected abstract String getText(T value);
    protected abstract Iterable<T> getChildren(T value);
    protected abstract N createNode(T value);

    private void populate(N parent, T value, int depth) {
        if (depth > 32) throw new IllegalStateException("Tree nesting limit reached");
        for (T child : getChildren(value)) {
            if (--remaining < 0) throw new IllegalStateException("Tree size limit reached");
            N node = createNode(child);
            parent.add(node);
            populate(node, child, depth + 1);
        }
    }

    public SearchTextField installSearchField() {
        if (search == null) {
            search = new SearchTextField();
            search.getTextEditor().getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent event) { filter(); }
                @Override public void removeUpdate(DocumentEvent event) { filter(); }
                @Override public void changedUpdate(DocumentEvent event) { filter(); }
            });
        }
        return search;
    }

    private void filter() {
        String query = search.getTextEditor().getText().strip().toLowerCase(Locale.ROOT);
        model.visible.clear();
        if (!query.isEmpty()) model.findMatches(root, query);
        model.query = query;
        model.reload();
        if (!query.isEmpty()) for (int row = 0; row < tree.getRowCount(); row++) tree.expandRow(row);
    }

    private final class FilteredModel extends DefaultTreeModel {
        private String query = "";
        private final Set<DefaultMutableTreeNode> visible = Collections.newSetFromMap(new IdentityHashMap<>());

        FilteredModel(N root) { super(root); }

        boolean findMatches(DefaultMutableTreeNode node, String query) {
            String name = getText(value(node));
            boolean matches = name != null && name.toLowerCase(Locale.ROOT).contains(query);
            for (int index = 0; index < node.getChildCount(); index++) {
                matches |= findMatches((DefaultMutableTreeNode) node.getChildAt(index), query);
            }
            if (matches) visible.add(node);
            return matches;
        }

        private boolean visible(Object node) { return query.isEmpty() || visible.contains(node); }

        @Override public int getChildCount(Object parent) {
            if (query.isEmpty()) return super.getChildCount(parent);
            int size = 0;
            for (int index = 0; index < super.getChildCount(parent); index++)
                if (visible(super.getChild(parent, index))) size++;
            return size;
        }

        @Override public Object getChild(Object parent, int offset) {
            if (query.isEmpty()) return super.getChild(parent, offset);
            for (int index = 0; index < super.getChildCount(parent); index++) {
                Object child = super.getChild(parent, index);
                if (visible(child) && offset-- == 0) return child;
            }
            throw new ArrayIndexOutOfBoundsException("Missing filter result");
        }

        @Override public int getIndexOfChild(Object parent, Object child) {
            if (query.isEmpty()) return super.getIndexOfChild(parent, child);
            int offset = 0;
            for (int index = 0; index < super.getChildCount(parent); index++) {
                Object candidate = super.getChild(parent, index);
                if (!visible(candidate)) continue;
                if (candidate == child) return offset;
                offset++;
            }
            return -1;
        }

        @Override public boolean isLeaf(Object node) { return getChildCount(node) == 0; }
    }
}
