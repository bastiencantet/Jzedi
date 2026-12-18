package com.intellij.openapi.ui;

import com.intellij.ui.JBColor;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Objects;
import javax.swing.SwingUtilities;

public class OnePixelDivider extends Divider {
    public static final Color BACKGROUND = new JBColor(new Color(0xd0d0d0), new Color(0x424242));
    protected Point myPoint;
    protected boolean myDragging;
    private final Splittable splitter;
    private boolean vertical;
    private boolean resizeEnabled = true;
    private boolean switchOrientation;

    public OnePixelDivider(boolean vertical, Splittable splitter) {
        super(null);
        this.splitter = Objects.requireNonNull(splitter);
        setBackground(BACKGROUND);
        setOrientation(vertical);
        var mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) {
                if (resizeEnabled && SwingUtilities.isLeftMouseButton(event)) myPoint = event.getPoint();
            }

            @Override public void mouseDragged(MouseEvent event) {
                if (!resizeEnabled || myPoint == null) return;
                var parent = splitter.asComponent();
                var point = SwingUtilities.convertPoint(OnePixelDivider.this, event.getPoint(), parent);
                int available = isVertical() ? parent.getHeight() - getHeight() : parent.getWidth() - getWidth();
                if (available <= 0) return;
                int position = isVertical() ? point.y - myPoint.y : point.x - myPoint.x;
                if (!myDragging) {
                    myDragging = true;
                    splitter.setDragging(true);
                }
                moveDivider((float) position / available);
                event.consume();
            }

            @Override public void mouseReleased(MouseEvent event) { finishDrag(); }

            @Override public void mouseClicked(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                if (switchOrientation && (event.isControlDown() || event.isMetaDown())) {
                    splitter.setOrientation(!splitter.getOrientation());
                    setOrientation(splitter.getOrientation());
                } else if (resizeEnabled && event.getClickCount() == 2) {
                    moveDivider(0.5f);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void moveDivider(float value) {
        float minimum = splitter.getMinProportion(true);
        float maximum = 1 - splitter.getMinProportion(false);
        if (minimum <= maximum) value = Math.max(minimum, Math.min(maximum, value));
        splitter.setProportion(Math.max(0, Math.min(1, value)));
    }

    private void finishDrag() {
        myPoint = null;
        if (myDragging) {
            myDragging = false;
            splitter.setDragging(false);
        }
    }

    @Override public void removeNotify() { finishDrag(); super.removeNotify(); }
    @Override public void setResizeEnabled(boolean enabled) {
        resizeEnabled = enabled;
        if (!enabled) finishDrag();
        updateCursor();
    }
    @Override public void setSwitchOrientationEnabled(boolean enabled) { switchOrientation = enabled; }

    @Override public void setOrientation(boolean value) {
        vertical = value;
        setPreferredSize(new Dimension(vertical ? 0 : 1, vertical ? 1 : 0));
        updateCursor();
    }

    private void updateCursor() {
        setCursor(resizeEnabled ? Cursor.getPredefinedCursor(vertical ? Cursor.N_RESIZE_CURSOR : Cursor.W_RESIZE_CURSOR)
                : Cursor.getDefaultCursor());
    }

    public boolean isVertical() { return vertical; }

    protected boolean noDeepestComponent(MouseEvent event, Component parent) {
        var point = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), parent);
        return SwingUtilities.getDeepestComponentAt(parent, point.x, point.y) == null;
    }
}
