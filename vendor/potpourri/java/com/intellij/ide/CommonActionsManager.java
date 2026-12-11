package com.intellij.ide;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import javax.swing.JComponent;

public final class CommonActionsManager {
    private static final CommonActionsManager INSTANCE = new CommonActionsManager();
    private CommonActionsManager() {}
    public static CommonActionsManager getInstance() { return INSTANCE; }

    public AnAction createExpandAllAction(TreeExpander tree, JComponent target) {
        return new AnAction("Expand All") {
            @Override public void update(AnActionEvent event) {
                event.getPresentation().setVisible(tree.isExpandAllVisible());
                event.getPresentation().setEnabled(tree.isExpandAllEnabled());
            }
            @Override public void actionPerformed(AnActionEvent event) { tree.expandAll(); }
        };
    }

    public AnAction createCollapseAllAction(TreeExpander tree, JComponent target) {
        return new AnAction("Collapse All") {
            @Override public void update(AnActionEvent event) {
                event.getPresentation().setVisible(tree.isCollapseAllVisible());
                event.getPresentation().setEnabled(tree.canCollapse());
            }
            @Override public void actionPerformed(AnActionEvent event) { tree.collapseAll(); }
        };
    }
}
