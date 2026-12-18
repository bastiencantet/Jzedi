package com.intellij.ui.dsl.gridLayout;

public final class UnscaledGapsYKt {
    private UnscaledGapsYKt() {}

    private record Values(int top, int bottom) implements UnscaledGapsY {
        @Override public int getTop() { return top; }
        @Override public int getBottom() { return bottom; }
        @Override public UnscaledGapsY copy(int top, int bottom) {
            return new Values(top, bottom);
        }
    }

    public static UnscaledGapsY UnscaledGapsY(int top, int bottom) {
        return new Values(top, bottom);
    }

    public static UnscaledGapsY UnscaledGapsY$default(int top, int bottom, int mask, Object marker) {
        return UnscaledGapsY((mask & 1) == 0 ? top : 0,
                (mask & 2) == 0 ? bottom : 0);
    }
}
