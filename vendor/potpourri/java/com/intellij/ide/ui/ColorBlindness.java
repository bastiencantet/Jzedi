package com.intellij.ide.ui;

public enum ColorBlindness {
    protanopia, deuteranopia, tritanopia, achromatopsia;

    public final String key = name();
}
