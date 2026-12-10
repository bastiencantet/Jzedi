package com.intellij.openapi.wm;

import java.util.List;
import java.util.Locale;
import javax.swing.SwingConstants;

public final class ToolWindowAnchor {
    public static final ToolWindowAnchor TOP = new ToolWindowAnchor("Top", SwingConstants.TOP);
    public static final ToolWindowAnchor LEFT = new ToolWindowAnchor("Left", SwingConstants.LEFT);
    public static final ToolWindowAnchor BOTTOM = new ToolWindowAnchor("Bottom", SwingConstants.BOTTOM);
    public static final ToolWindowAnchor RIGHT = new ToolWindowAnchor("Right", SwingConstants.RIGHT);
    public static final List<ToolWindowAnchor> VALUES = List.of(TOP, LEFT, BOTTOM, RIGHT);
    private final String label;
    private final int orientation;

    private ToolWindowAnchor(String label, int orientation) {
        this.label = label;
        this.orientation = orientation;
    }

    public String toString() { return label.toLowerCase(Locale.ROOT); }
    public String getDisplayName() { return toString(); }
    public String getCapitalizedDisplayName() { return label; }
    public boolean isHorizontal() { return this == TOP || this == BOTTOM; }
    public boolean isSplitVertically() { return !isHorizontal(); }

    public static ToolWindowAnchor fromText(String text) {
        for (var anchor : VALUES) if (anchor.toString().equals(text)) return anchor;
        throw new IllegalArgumentException("Invalid window position: " + text);
    }

    public static ToolWindowAnchor get(int orientation) {
        for (var anchor : VALUES) if (anchor.orientation == orientation) return anchor;
        throw new IllegalArgumentException("Invalid window orientation: " + orientation);
    }
}
