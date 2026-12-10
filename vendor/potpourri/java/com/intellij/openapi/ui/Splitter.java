package com.intellij.openapi.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.plaf.basic.BasicSplitPaneUI;

public class Splitter extends JPanel {
    private final JSplitPane panes;
    private final JPanel divider = new JPanel();
    private JComponent first, second;
    private boolean honorMinimum = true;
    private float proportion;

    public Splitter(boolean vertical, float proportion) {
        super(new BorderLayout());
        panes = new JSplitPane(vertical ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT, null, null);
        panes.setContinuousLayout(true);
        panes.setBorder(null);
        add(panes);
        panes.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, event -> {
            int extent = vertical ? panes.getHeight() : panes.getWidth();
            int available = extent - panes.getDividerSize();
            int position = panes.getDividerLocation();
            if (available > 0 && position >= 0)
                this.proportion = Math.min(1, (float) position / available);
        });
        divider.addPropertyChangeListener("background", event -> {
            if (panes.getUI() instanceof BasicSplitPaneUI ui && ui.getDivider() != null)
                ui.getDivider().setBackground(divider.getBackground());
        });
        setProportion(proportion);
    }

    public JPanel getDivider() { return divider; }
    public JComponent getFirstComponent() { return first; }
    public JComponent getSecondComponent() { return second; }
    public float getProportion() { return proportion; }

    public void setFirstComponent(JComponent value) {
        first = value;
        panes.setLeftComponent(asPane(value));
    }

    public void setSecondComponent(JComponent value) {
        second = value;
        panes.setRightComponent(asPane(value));
    }

    public void setHonorComponentsMinimumSize(boolean honor) {
        if (honorMinimum == honor) return;
        honorMinimum = honor;
        panes.setLeftComponent(asPane(first));
        panes.setRightComponent(asPane(second));
    }

    private JComponent asPane(JComponent component) {
        if (component == null || honorMinimum) return component;
        var panel = new JPanel(new BorderLayout());
        panel.setMinimumSize(new Dimension());
        panel.add(component);
        return panel;
    }

    public void setProportion(float value) {
        if (!Float.isFinite(value) || value < 0 || value > 1)
            throw new IllegalArgumentException("Splitter proportion must be between zero and one");
        proportion = value;
        panes.setResizeWeight(value);
        paneLocation();
    }

    private void paneLocation() {
        if (panes.getWidth() > 0 && panes.getHeight() > 0) panes.setDividerLocation(proportion);
    }

    @Override public void addNotify() {
        super.addNotify();
        javax.swing.SwingUtilities.invokeLater(this::paneLocation);
    }
}
