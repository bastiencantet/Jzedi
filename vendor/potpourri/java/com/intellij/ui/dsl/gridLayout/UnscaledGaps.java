package com.intellij.ui.dsl.gridLayout;

public record UnscaledGaps(int top, int left, int bottom, int right) {
    public static final UnscaledGaps EMPTY = new UnscaledGaps(0, 0, 0, 0);

    public int getTop() { return top; }
    public int getLeft() { return left; }
    public int getBottom() { return bottom; }
    public int getRight() { return right; }
}
