package com.intellij.openapi.ui;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.util.ActionCallback;
import com.intellij.ui.treeStructure.Tree;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

/** A tree of settings entries and the editable form for the selected entry. */
public abstract class MasterDetailsComponent implements Configurable {
    protected final MyNode myRoot = new MyNode(null);
    private final DefaultTreeModel model = new DefaultTreeModel(myRoot);
    protected final Tree myTree = new Tree(model);
    private final LinkedHashMap<NamedConfigurable<?>, JComponent> editors = new LinkedHashMap<>();
    private final JPanel details = new JPanel(new BorderLayout());
    private JPanel form;
    private boolean treeInitialized;
    private final List<Object> removed = new ArrayList<>();

    public static class MyNode extends DefaultMutableTreeNode {
        public MyNode(NamedConfigurable<?> configurable) { super(configurable); }
        public NamedConfigurable<?> getConfigurable() { return (NamedConfigurable<?>) getUserObject(); }
        public String getDisplayName() { return getConfigurable() == null ? "" : getConfigurable().getDisplayName(); }
        @Override public String toString() { return getDisplayName(); }
    }

    protected void initTree() {
        if (treeInitialized) return;
        treeInitialized = true;
        myTree.setRootVisible(false);
        myTree.addTreeSelectionListener(event -> showSelection());
    }

    public void initUi() {}

    @Override public JComponent createComponent() {
        if (form == null) {
            if (!treeInitialized) initTree();
            initUi();
            var master = new JPanel(new BorderLayout());
            var actions = new DefaultActionGroup(createActions(false));
            var toolbar = ActionManager.getInstance().createActionToolbar("MasterDetails", actions, true);
            toolbar.setTargetComponent(myTree);
            master.add(toolbar.getComponent(), BorderLayout.NORTH);
            master.add(new JScrollPane(myTree));
            form = new JPanel(new BorderLayout());
            form.add(new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, master, details));
        }
        return form;
    }

    protected List<AnAction> createActions(boolean fromPopup) { return List.of(); }
    protected String getEmptySelectionString() { return "Select an item"; }
    protected void processRemovedItems() {}
    protected final List<Object> getRemovedItems() { return List.copyOf(removed); }

    protected void addNode(MyNode node, MyNode parent) {
        model.insertNodeInto(node, parent, parent.getChildCount());
    }

    protected void removeNodes(List<? extends MyNode> nodes) {
        for (var node : nodes) {
            if (node.getParent() == null) continue;
            var editor = node.getConfigurable();
            if (editor != null) {
                removed.add(editor.getEditableObject());
                if (editors.remove(editor) != null) editor.disposeUIResources();
            }
            model.removeNodeFromParent(node);
        }
        if (myTree.isSelectionEmpty() && myTree.getRowCount() > 0) myTree.setSelectionRow(0);
        showSelection();
    }

    protected Object getSelectedObject() {
        var configurable = selectedConfigurable();
        return configurable == null ? null : configurable.getEditableObject();
    }

    private NamedConfigurable<?> selectedConfigurable() {
        return myTree.getLastSelectedPathComponent() instanceof MyNode node ? node.getConfigurable() : null;
    }

    protected boolean isInitialized(NamedConfigurable<?> configurable) { return editors.containsKey(configurable); }

    public void selectNodeInTree(String name) {
        var nodes = myRoot.breadthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            if (nodes.nextElement() instanceof MyNode node && name.equals(node.getDisplayName())) {
                selectNodeInTree(node);
                return;
            }
        }
    }

    public ActionCallback selectNodeInTree(DefaultMutableTreeNode node) {
        if (node.getRoot() != myRoot) return ActionCallback.REJECTED;
        var path = new TreePath(node.getPath());
        myTree.setSelectionPath(path);
        myTree.scrollPathToVisible(path);
        return ActionCallback.DONE;
    }

    private void showSelection() {
        var configurable = selectedConfigurable();
        var component = configurable == null ? new JLabel(getEmptySelectionString()) : editors.computeIfAbsent(configurable, editor -> {
            var view = editor.createComponent();
            editor.reset();
            return view;
        });
        details.removeAll();
        if (component != null) details.add(component);
        details.revalidate();
        details.repaint();
    }

    @Override public void reset() {
        removed.clear();
        var remaining = new java.util.HashSet<NamedConfigurable<?>>();
        var nodes = myRoot.breadthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            if (nodes.nextElement() instanceof MyNode node) remaining.add(node.getConfigurable());
        }
        editors.keySet().removeIf(editor -> {
            if (remaining.contains(editor)) { editor.reset(); return false; }
            editor.disposeUIResources();
            return true;
        });
        model.reload();
        if (myTree.getRowCount() > 0) myTree.setSelectionRow(0);
        showSelection();
    }

    @Override public boolean isModified() {
        return !removed.isEmpty() || editors.keySet().stream().anyMatch(NamedConfigurable::isModified);
    }

    @Override public void apply() throws ConfigurationException {
        for (var editor : editors.keySet()) if (editor.isModified()) editor.apply();
        processRemovedItems();
        removed.clear();
    }

    @Override public void cancel() {
        for (var editor : editors.keySet()) editor.cancel();
    }

    @Override public void disposeUIResources() {
        for (var editor : editors.keySet()) editor.disposeUIResources();
        editors.clear();
        removed.clear();
        details.removeAll();
    }

    public class MyDeleteAction extends AnAction implements com.intellij.openapi.project.DumbAware {
        private final java.util.function.Predicate<Object[]> canRemove;

        public MyDeleteAction() { this(null); }
        public MyDeleteAction(java.util.function.Predicate<Object[]> canRemove) {
            super("Remove");
            this.canRemove = canRemove;
        }

        private List<MyNode> selection() {
            var paths = myTree.getSelectionPaths();
            if (paths == null) return List.of();
            var nodes = new ArrayList<MyNode>();
            for (var path : paths) {
                if (!(path.getLastPathComponent() instanceof MyNode node) || node.getConfigurable() == null)
                    return List.of();
                nodes.add(node);
            }
            return canRemove == null || canRemove.test(nodes.toArray()) ? nodes : List.of();
        }

        @Override public void update(AnActionEvent event) {
            event.getPresentation().setEnabled(!selection().isEmpty());
        }
        @Override public void actionPerformed(AnActionEvent event) {
            var nodes = selection();
            if (!nodes.isEmpty()) removeNodes(nodes);
        }
    }
}
