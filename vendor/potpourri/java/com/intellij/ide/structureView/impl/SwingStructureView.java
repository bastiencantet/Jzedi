package com.intellij.ide.structureView.impl;

import com.intellij.ide.structureView.*;
import com.intellij.ide.util.treeView.AbstractTreeNode;
import com.intellij.ide.util.treeView.smartTree.Group;
import com.intellij.ide.util.treeView.smartTree.ProvidingTreeModel;
import com.intellij.ide.util.treeView.smartTree.TreeElement;
import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import potpourri.WindowPool;

/** A disposable tree view of a live structure model. */
public final class SwingStructureView implements StructureView {
    private static final int MAX_TREE_DEPTH = 256;
    private static final int MAX_TREE_NODES = 40_000;

    private final FileEditor fileEditor;
    private final StructureViewModel model;
    private final Project project;
    private final ClassLoader loader = WindowPool.pluginCallerLoader();
    private final JTree tree = new JTree();
    private final JScrollPane component = new JScrollPane(tree);
    private final Runnable disconnect;
    private final FileEditorPositionListener caretListener = this::followEditor;
    private final ModelListener modelListener = this::refresh;
    private Selection saved;
    private boolean storeEnabled = true;
    private volatile boolean disposed;

    public SwingStructureView(FileEditor fileEditor, StructureViewModel model, Project project, boolean rootVisible) {
        this.fileEditor = fileEditor;
        this.model = Objects.requireNonNull(model);
        this.project = Objects.requireNonNull(project);
        tree.setRootVisible(rootVisible);
        tree.getAccessibleContext().setAccessibleName("File structure");
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree source, Object row, boolean selected,
                    boolean expanded, boolean leaf, int index, boolean hasFocus) {
                super.getTreeCellRendererComponent(source, row, selected, expanded, leaf, index, hasFocus);
                if (row instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof TreeElement element) {
                    var presentation = element.getPresentation();
                    if (presentation != null) {
                        setText(presentation.getPresentableText());
                        putClientProperty("html.disable", true);
                        setIcon(presentation.getIcon(expanded));
                    }
                }
                return this;
            }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event))
                    inWorker(() -> navigateToSelectedElement(true));
            }
        });
        tree.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "structure.navigate");
        tree.getActionMap().put("structure.navigate", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { inWorker(() -> navigateToSelectedElement(true)); }
        });
        rebuild();
        model.addEditorPositionListener(caretListener);
        model.addModelListener(modelListener);
        disconnect = Disposer.registerWithDisposal(project, this::dispose);
    }

    @Override public JComponent getComponent() { return component; }
    @Override public StructureViewModel getTreeModel() { return model; }

    @Override public boolean navigateToSelectedElement(boolean requestFocus) {
        if (disposed || project.isDisposed()) return false;
        var path = tree.getSelectionPath();
        if (path == null || !(element(path) instanceof StructureViewTreeElement entry)) return false;
        Object target = entry.getValue();
        if (target instanceof PsiElement psi && psi.isValid() && fileEditor instanceof TextEditor text) {
            var editor = text.getEditor();
            var file = psi.getContainingFile();
            if (file != null && editor.getProject() == project && !editor.isDisposed()
                    && (file == PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument())
                    || file.getVirtualFile() != null && file.getVirtualFile() == editor.getVirtualFile())) {
                editor.getCaretModel().moveToOffset(psi.getTextOffset());
                editor.getScrollingModel().scrollToCaret(ScrollType.CENTER);
                if (requestFocus) editor.getContentComponent().requestFocusInWindow();
                return true;
            }
        }
        if (!entry.canNavigate()) return false;
        entry.navigate(requestFocus);
        return true;
    }

    @Override public void centerSelectedRow() {
        var selected = tree.getSelectionPath();
        if (selected == null) return;
        var bounds = tree.getPathBounds(selected);
        if (bounds == null) return;
        var viewport = component.getViewport();
        var position = viewport.getViewPosition();
        int center = bounds.y + bounds.height / 2 - viewport.getExtentSize().height / 2;
        position.y = Math.max(0, Math.min(center, tree.getHeight() - viewport.getExtentSize().height));
        viewport.setViewPosition(position);
    }

    @Override public void storeState() { if (storeEnabled && !disposed) saved = capture(); }
    @Override public void restoreState() { if (!disposed && saved != null) restore(saved); }
    @Override public void disableStoreState() { storeEnabled = false; saved = null; }

    private void refresh() { onEdt(() -> { if (!disposed && !project.isDisposed()) rebuild(); }); }

    private void rebuild() {
        var retained = capture();
        var root = model.getRoot();
        if (root == null) {
            tree.setModel(new DefaultTreeModel(new DefaultMutableTreeNode()));
            return;
        }
        var seen = Collections.newSetFromMap(new IdentityHashMap<TreeElement, Boolean>());
        var count = new int[] {0};
        var treeRoot = build(root, 0, seen, count);
        tree.setModel(new DefaultTreeModel(treeRoot));
        if (model instanceof StructureViewModel.ExpandInfoProvider expansion) {
            expand(treeRoot, new TreePath(treeRoot), expansion);
        }
        restore(retained);
    }

    private DefaultMutableTreeNode build(TreeElement element, int depth, Set<TreeElement> ancestry, int[] count) {
        var node = new DefaultMutableTreeNode(element);
        if (++count[0] >= MAX_TREE_NODES || depth >= MAX_TREE_DEPTH || !ancestry.add(element)) return node;
        try {
            if (model instanceof StructureViewModel.ElementInfoProvider info && element instanceof StructureViewTreeElement entry
                    && info.isAlwaysLeaf(entry)) return node;
            for (var child : children(element)) {
                if (count[0] >= MAX_TREE_NODES) break;
                node.add(build(child, depth + 1, ancestry, count));
            }
            return node;
        } finally { ancestry.remove(element); }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<TreeElement> children(TreeElement element) {
        var children = new ArrayList<TreeElement>();
        Collections.addAll(children, element.getChildren());
        if (model instanceof ProvidingTreeModel providing) {
            for (var provider : providing.getNodeProviders())
                if (providing.isEnabled(provider)) children.addAll(provider.provideNodes(element));
        }
        children.removeIf(Objects::isNull);
        for (var filter : model.getFilters()) children.removeIf(item -> filter.isVisible(item) == filter.isReverted());
        if (!(element instanceof GroupNode) && model.getGroupers().length != 0) {
            var parent = new AbstractTreeNode<TreeElement>(project, element) {
                @Override public List<AbstractTreeNode<?>> getChildren() { return List.of(); }
            };
            for (var grouper : model.getGroupers()) {
                for (var group : grouper.group(parent, List.copyOf(children))) {
                    children.removeAll(group.getChildren());
                    children.add(new GroupNode(group));
                }
            }
        }
        Comparator<TreeElement> comparator = (first, second) -> 0;
        for (var sorter : model.getSorters()) comparator = comparator.thenComparing((Comparator<TreeElement>) sorter.getComparator());
        children.sort(comparator);
        return children;
    }

    private void expand(DefaultMutableTreeNode node, TreePath path, StructureViewModel.ExpandInfoProvider policy) {
        var item = node.getUserObject();
        if (node.getChildCount() == 0) return;
        if (path.getPathCount() <= policy.getMinimumAutoExpandDepth()
                || item instanceof StructureViewTreeElement entry && policy.isAutoExpand(entry)
                || policy.isSmartExpand() && node.getChildCount() == 1) tree.expandPath(path);
        if (tree.isExpanded(path)) {
            for (int i = 0; i < node.getChildCount(); i++) {
                var child = (DefaultMutableTreeNode) node.getChildAt(i);
                expand(child, path.pathByAddingChild(child), policy);
            }
        }
    }

    private void followEditor() {
        onEdt(() -> {
            if (disposed) return;
            var target = model.getCurrentEditorElement();
            if (target == null) return;
            var nodes = ((DefaultMutableTreeNode) tree.getModel().getRoot()).depthFirstEnumeration();
            while (nodes.hasMoreElements()) {
                var node = (DefaultMutableTreeNode) nodes.nextElement();
                if (node.getUserObject() instanceof StructureViewTreeElement entry && Objects.equals(target, entry.getValue())) {
                    var path = new TreePath(node.getPath());
                    tree.setSelectionPath(path);
                    tree.scrollPathToVisible(path);
                    return;
                }
            }
        });
    }

    private record GroupNode(Group group) implements TreeElement {
        @Override public ItemPresentation getPresentation() { return group.getPresentation(); }
        @Override public TreeElement[] getChildren() { return group.getChildren().toArray(TreeElement[]::new); }
    }

    private record Step(String label, int sibling) {}
    private record Selection(List<Step> selected, List<List<Step>> expanded) {}

    private Selection capture() {
        Object root = tree.getModel().getRoot();
        var expanded = root == null ? null : tree.getExpandedDescendants(new TreePath(root));
        var paths = new ArrayList<List<Step>>();
        if (expanded != null) while (expanded.hasMoreElements()) paths.add(describe(expanded.nextElement()));
        return new Selection(describe(tree.getSelectionPath()), List.copyOf(paths));
    }

    private static List<Step> describe(TreePath path) {
        if (path == null) return List.of();
        var result = new ArrayList<Step>();
        for (Object part : path.getPath()) {
            var node = (DefaultMutableTreeNode) part;
            var label = label(node);
            int sibling = 0;
            var parent = node.getParent();
            if (parent != null) {
                for (int i = 0; i < parent.getIndex(node); i++) {
                    if (label.equals(label((DefaultMutableTreeNode) parent.getChildAt(i)))) sibling++;
                }
            }
            result.add(new Step(label, sibling));
        }
        return result;
    }

    private void restore(Selection selection) {
        for (var expanded : selection.expanded) {
            var path = resolve(expanded);
            if (path != null) tree.expandPath(path);
        }
        var selected = resolve(selection.selected);
        if (selected != null) tree.setSelectionPath(selected);
    }

    private TreePath resolve(List<Step> steps) {
        if (steps.isEmpty()) return null;
        var root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        if (!steps.get(0).label.equals(label(root))) return null;
        var node = root;
        for (int depth = 1; depth < steps.size(); depth++) {
            var step = steps.get(depth);
            int sibling = 0;
            DefaultMutableTreeNode match = null;
            for (int i = 0; i < node.getChildCount(); i++) {
                var child = (DefaultMutableTreeNode) node.getChildAt(i);
                if (step.label.equals(label(child)) && step.sibling == sibling++) { match = child; break; }
            }
            if (match == null) return null;
            node = match;
        }
        return new TreePath(node.getPath());
    }

    private static String label(DefaultMutableTreeNode node) {
        var value = node.getUserObject();
        return value instanceof TreeElement item && item.getPresentation() != null
                ? Objects.toString(item.getPresentation().getPresentableText(), "") : Objects.toString(value, "");
    }

    private static Object element(TreePath path) {
        return ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        model.removeModelListener(modelListener);
        model.removeEditorPositionListener(caretListener);
        model.dispose();
        disconnect.run();
        onEdt(() -> {
            tree.setModel(new DefaultTreeModel(new DefaultMutableTreeNode()));
            saved = null;
        });
    }

    private void onEdt(Runnable operation) {
        if (SwingUtilities.isEventDispatchThread()) inWorker(operation);
        else SwingUtilities.invokeLater(() -> inWorker(operation));
    }

    private void inWorker(Runnable operation) {
        var thread = Thread.currentThread();
        var old = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        try { operation.run(); }
        finally { thread.setContextClassLoader(old); }
    }
}
