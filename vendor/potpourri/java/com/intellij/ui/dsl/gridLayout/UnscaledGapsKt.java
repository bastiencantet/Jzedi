package com.intellij.ui.dsl.gridLayout;

public final class UnscaledGapsKt {
    private UnscaledGapsKt() {}

    private record Values(int top, int left, int bottom, int right) implements UnscaledGaps {
        @Override public int getTop() { return top; }
        @Override public int getLeft() { return left; }
        @Override public int getBottom() { return bottom; }
        @Override public int getRight() { return right; }
        @Override public UnscaledGaps copy(int top, int left, int bottom, int right) {
            return new Values(top, left, bottom, right);
        }
    }

    public static UnscaledGaps UnscaledGaps(int size) {
        return UnscaledGaps(size, size, size, size);
    }

    public static UnscaledGaps toUnscaledGaps(java.awt.Insets insets) {
        return UnscaledGaps(insets.top, insets.left, insets.bottom, insets.right);
    }

    public static UnscaledGaps UnscaledGaps(int top, int left, int bottom, int right) {
        return new Values(top, left, bottom, right);
    }

    public static UnscaledGaps UnscaledGaps$default(int top, int left, int bottom, int right, int mask, Object marker) {
        return UnscaledGaps((mask & 1) == 0 ? top : 0,
                (mask & 2) == 0 ? left : 0,
                (mask & 4) == 0 ? bottom : 0,
                (mask & 8) == 0 ? right : 0);
    }
}
