package com.intellij.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import javax.swing.JCheckBox;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.tree.TreeCellRenderer;

public class CheckboxTree extends CheckboxTreeBase {
    public CheckboxTree(CheckboxTreeCellRenderer renderer, CheckedTreeNode root, CheckPolicy policy) {
        super(renderer, root, policy);
    }

    public abstract static class CheckboxTreeCellRenderer extends JPanel implements TreeCellRenderer {
        private final JCheckBox check = new JCheckBox();
        private final ColoredTreeCellRenderer text = new ColoredTreeCellRenderer() {
            @Override public void customizeCellRenderer(JTree tree, Object value, boolean selected,
                                                        boolean expanded, boolean leaf, int row, boolean focus) {
                CheckboxTreeCellRenderer.this.customizeRenderer(tree, value, selected, expanded, leaf, row, focus);
            }
        };

        public CheckboxTreeCellRenderer() { this(false, false); }

        public CheckboxTreeCellRenderer(boolean opaque, boolean textOpaque) {
            super(new BorderLayout());
            setOpaque(opaque);
            check.setOpaque(false);
            text.setOpaque(textOpaque);
            add(check, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
        }

        public ColoredTreeCellRenderer getTextRenderer() { return text; }
        public JCheckBox getCheckbox() { return check; }

        @Override public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected,
                                                               boolean expanded, boolean leaf, int row, boolean focus) {
            boolean enabled = tree.isEnabled();
            if (value instanceof CheckedTreeNode node) {
                check.setSelected(node.isChecked());
                enabled &= node.isEnabled();
            } else {
                check.setSelected(false);
            }
            check.setEnabled(enabled);
            setEnabled(enabled);
            text.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
            return this;
        }

        public abstract void customizeRenderer(JTree tree, Object value, boolean selected,
                                               boolean expanded, boolean leaf, int row, boolean focus);
    }
}
