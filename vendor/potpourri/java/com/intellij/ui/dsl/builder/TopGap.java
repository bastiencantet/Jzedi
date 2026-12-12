package com.intellij.ui.dsl.builder;

public enum TopGap {
    NONE(0), SMALL(8), MEDIUM(20);

    final int pixels;

    TopGap(int pixels) { this.pixels = pixels; }
}
