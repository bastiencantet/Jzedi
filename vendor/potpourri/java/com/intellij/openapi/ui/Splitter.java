package com.intellij.openapi.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.plaf.basic.BasicSplitPaneUI;

public class Splitter extends JPanel implements Splittable {
    public enum LackOfSpaceStrategy { SIMPLE_RATIO, HONOR_THE_FIRST_MIN_SIZE, HONOR_THE_SECOND_MIN_SIZE }

    private boolean vertical;
    private boolean dragging;
    private LackOfSpaceStrategy lackOfSpaceStrategy = LackOfSpaceStrategy.SIMPLE_RATIO;
    private boolean adjustingDivider;
    private final JSplitPane panes;
    private final JPanel divider = new JPanel();
    private JComponent first, second;
    private boolean honorMinimum = true;
    private float proportion;

    public Splitter(boolean vertical, float proportion) {
        super(new BorderLayout());
        this.vertical = vertical;
        panes = new JSplitPane(vertical ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT, null, null);
        panes.setContinuousLayout(true);
        panes.setBorder(null);
        add(panes);
        panes.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, event -> {
            if (adjustingDivider) return;
            int extent = this.vertical ? panes.getHeight() : panes.getWidth();
            int available = extent - panes.getDividerSize();
            int position = panes.getDividerLocation();
            if (available <= 0 || position < 0) return;
            this.proportion = Math.min(1, (float) position / available);
            dividerMoved();
        });
        divider.addPropertyChangeListener("background", event -> {
            if (panes.getUI() instanceof BasicSplitPaneUI ui && ui.getDivider() != null)
                ui.getDivider().setBackground(divider.getBackground());
        });
        setProportion(proportion);
    }

    protected void setDividerSize(int size) { panes.setDividerSize(size); }

    protected void dividerMoved() {}

    public void setLackOfSpaceStrategy(LackOfSpaceStrategy strategy) {
        lackOfSpaceStrategy = Objects.requireNonNull(strategy);
        revalidate();
    }

    @Override public void doLayout() {
        super.doLayout();
        if (!honorMinimum || lackOfSpaceStrategy == LackOfSpaceStrategy.SIMPLE_RATIO || first == null || second == null)
            return;
        int available = (vertical ? panes.getHeight() : panes.getWidth()) - panes.getDividerSize();
        if (available < 0) return;
        int firstMinimum = axis(first.getMinimumSize());
        int secondMinimum = axis(second.getMinimumSize());
        int position = Math.round(available * proportion);
        if (firstMinimum + secondMinimum > available) {
            position = lackOfSpaceStrategy == LackOfSpaceStrategy.HONOR_THE_FIRST_MIN_SIZE
                    ? Math.min(available, firstMinimum) : Math.max(0, available - secondMinimum);
        } else {
            position = Math.max(firstMinimum, Math.min(position, available - secondMinimum));
        }
        adjustingDivider = true;
        try {
            panes.setDividerLocation(position);
            panes.doLayout();
        } finally {
            adjustingDivider = false;
        }
    }

    private int axis(Dimension size) { return vertical ? size.height : size.width; }

    @Override public boolean getOrientation() { return vertical; }
    @Override public void setOrientation(boolean value) {
        if (vertical == value) return;
        vertical = value;
        adjustingDivider = true;
        try {
            panes.setOrientation(value ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT);
        } finally {
            adjustingDivider = false;
        }
        paneLocation();
        revalidate();
    }

    @Override public java.awt.Component asComponent() { return this; }

    @Override public void setDragging(boolean value) {
        boolean previous = dragging;
        dragging = value;
        firePropertyChange("dragging", previous, value);
    }

    @Override public float getMinProportion(boolean forFirst) {
        var component = forFirst ? first : second;
        if (!honorMinimum || component == null || !component.isVisible()) return 0;
        int available = axis(getSize()) - panes.getDividerSize();
        if (available <= 0) return 0;
        return Math.max(0, Math.min(1, (float) axis(component.getMinimumSize()) / available));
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

    @Override public void setProportion(float value) {
        if (!Float.isFinite(value) || value < 0 || value > 1)
            throw new IllegalArgumentException("Splitter proportion must be between zero and one");
        proportion = value;
        panes.setResizeWeight(value);
        paneLocation();
    }

    private void paneLocation() {
        if (panes.getWidth() <= 0 || panes.getHeight() <= 0) return;
        adjustingDivider = true;
        try {
            panes.setDividerLocation(proportion);
        } finally {
            adjustingDivider = false;
        }
    }

    @Override public void addNotify() {
        super.addNotify();
        javax.swing.SwingUtilities.invokeLater(this::paneLocation);
    }
}
