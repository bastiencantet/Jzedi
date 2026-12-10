package com.intellij.ui.dsl.builder;

public enum RightGap {
    SMALL(6), COLUMNS(18);

    final int pixels;

    RightGap(int pixels) { this.pixels = pixels; }
}
