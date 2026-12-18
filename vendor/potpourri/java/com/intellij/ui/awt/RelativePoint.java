package com.intellij.ui.awt;

import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;

public final class RelativePoint {
    private final Component component;
    private final Point point;

    public RelativePoint(Point screenPoint) {
        this.component = null;
        this.point = new Point(screenPoint);
    }

    public RelativePoint(MouseEvent event) {
        this(event.getComponent(), event.getPoint());
    }

    public RelativePoint(Component component, Point point) {
        this.component = java.util.Objects.requireNonNull(component);
        this.point = new Point(point);
    }

    public Component getComponent() { return component; }
    public Point getPoint() { return new Point(point); }
    public Point getScreenPoint() {
        var screen = new Point(point);
        if (component != null) SwingUtilities.convertPointToScreen(screen, component);
        return screen;
    }
    public RelativePoint getPointOn(Component target) {
        if (component != null) return new RelativePoint(target, SwingUtilities.convertPoint(component, point, target));
        var relative = new Point(point);
        SwingUtilities.convertPointFromScreen(relative, target);
        return new RelativePoint(target, relative);
    }
}
