package com.intellij.ui.components;

import java.awt.Component;
import java.awt.Insets;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;

public class JBTabbedPane extends JTabbedPane implements HierarchyListener {
    public static final String LABEL_FROM_TABBED_PANE = "JBTabbedPane.labelFromTabbedPane";
    private static final Object APPLIED_PADDING = new Object();
    private Insets tabComponentInsets;

    public JBTabbedPane() { super(); }
    public JBTabbedPane(int placement) { super(placement); }
    public JBTabbedPane(int placement, int policy) { super(placement, policy); }

    @Override public void insertTab(String title, Icon icon, Component component, String tip, int index) {
        super.insertTab(title, icon, component, tip, index);
        int inserted = component == null ? index : indexOfComponent(component);
        if (inserted < 0) return;
        var label = new JLabel(title, icon, JLabel.LEADING);
        label.putClientProperty(LABEL_FROM_TABBED_PANE, Boolean.TRUE);
        label.setToolTipText(tip);
        setTabComponentAt(inserted, label);
        prepare(component);
    }

    @Override public void setTitleAt(int index, String title) {
        super.setTitleAt(index, title);
        if (getTabComponentAt(index) instanceof JLabel label &&
            Boolean.TRUE.equals(label.getClientProperty(LABEL_FROM_TABBED_PANE))) label.setText(title);
    }

    @Override public void setComponentAt(int index, Component component) {
        super.setComponentAt(index, component);
        prepare(component);
    }

    private void prepare(Component component) {
        if (component instanceof JComponent view && tabComponentInsets != null) {
            Insets insets = getInsetsForTabComponent();
            var padding = BorderFactory.createEmptyBorder(insets.top, insets.left, insets.bottom, insets.right);
            var prior = view.getBorder();
            if (prior instanceof javax.swing.border.CompoundBorder compound &&
                compound == view.getClientProperty(APPLIED_PADDING)) prior = compound.getInsideBorder();
            var padded = BorderFactory.createCompoundBorder(padding, prior);
            view.setBorder(padded);
            view.putClientProperty(APPLIED_PADDING, padded);
        }
        revalidate();
        repaint();
    }

    protected Insets getInsetsForTabComponent() { return tabComponentInsets; }
    public Insets getTabComponentInsets() { return tabComponentInsets; }
    public void setTabComponentInsets(Insets insets) { tabComponentInsets = insets; }
    @Override public void hierarchyChanged(HierarchyEvent event) { repaint(); }
}
