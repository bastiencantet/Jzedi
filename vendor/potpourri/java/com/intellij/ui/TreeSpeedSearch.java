package com.intellij.ui;

import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.containers.Convertor;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.Function;
import javax.swing.JTree;
import javax.swing.tree.TreePath;

public class TreeSpeedSearch {
    private static final String PROPERTY = "bridge.treeSpeedSearch";
    private final JTree tree;
    private final boolean allowExpand;
    private final Function<? super TreePath, String> text;
    private long lastKey;
    private String query = "";

    public TreeSpeedSearch(JTree tree) {
        this(tree, true, path -> String.valueOf(path.getLastPathComponent()));
    }

    protected TreeSpeedSearch(JTree tree, Void marker) { this(tree); }
    protected TreeSpeedSearch(JTree tree, boolean expand, Void marker, Function<? super TreePath, String> text) {
        this(tree, expand, text);
    }
    public TreeSpeedSearch(Tree tree, Convertor<? super TreePath, String> text) { this(tree, text, true); }
    public TreeSpeedSearch(JTree tree, Convertor<? super TreePath, String> text) { this(tree, text, true); }
    public TreeSpeedSearch(Tree tree, Convertor<? super TreePath, String> text, boolean expand) {
        this((JTree) tree, text, expand);
    }
    public TreeSpeedSearch(JTree tree, Convertor<? super TreePath, String> text, boolean expand) {
        this(tree, expand, text == null ? path -> String.valueOf(path.getLastPathComponent()) : text::convert);
    }

    public TreeSpeedSearch(JTree tree, boolean allowExpand, Function<? super TreePath, String> text) {
        this.tree = tree;
        this.allowExpand = allowExpand;
        this.text = text;
        if (tree.getClientProperty(PROPERTY) instanceof TreeSpeedSearch) return;
        tree.putClientProperty(PROPERTY, this);
        tree.addKeyListener(new KeyAdapter() {
            @Override public void keyTyped(KeyEvent event) {
                char character = event.getKeyChar();
                if (tree.isEditing() || event.isControlDown() || event.isMetaDown() || Character.isISOControl(character)) return;
                if (event.getWhen() - lastKey > 1200) query = "";
                lastKey = event.getWhen();
                query += String.valueOf(character).toLowerCase(Locale.ROOT);
                selectMatch();
                event.consume();
            }
        });
    }

    public static TreeSpeedSearch installOn(JTree tree, boolean allowExpand, Function<? super TreePath, String> text) {
        if (tree.getClientProperty(PROPERTY) instanceof TreeSpeedSearch search) return search;
        return new TreeSpeedSearch(tree, allowExpand, text);
    }

    private void selectMatch() {
        var pending = new ArrayDeque<TreePath>();
        if (allowExpand && tree.getModel().getRoot() != null) pending.add(new TreePath(tree.getModel().getRoot()));
        else for (int row = 0; row < tree.getRowCount(); row++) pending.add(tree.getPathForRow(row));
        while (!pending.isEmpty()) {
            var path = pending.removeFirst();
            if (path.getPathCount() > 1 || tree.isRootVisible()) {
                var label = text.apply(path);
                if (label != null && label.toLowerCase(Locale.ROOT).contains(query)) {
                    tree.setSelectionPath(path);
                    tree.scrollPathToVisible(path);
                    return;
                }
            }
            if (allowExpand) {
                var node = path.getLastPathComponent();
                for (int index = 0; index < tree.getModel().getChildCount(node); index++)
                    pending.addLast(path.pathByAddingChild(tree.getModel().getChild(node, index)));
            }
        }
    }
}
