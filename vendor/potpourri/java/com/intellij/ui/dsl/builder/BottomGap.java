package com.intellij.ui.dsl.builder;

public enum BottomGap {
    NONE(0), SMALL(8), MEDIUM(20);

    final int pixels;

    BottomGap(int pixels) { this.pixels = pixels; }
}
