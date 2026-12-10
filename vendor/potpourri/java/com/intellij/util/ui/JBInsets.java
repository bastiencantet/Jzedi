package com.intellij.util.ui;

import java.awt.Insets;

public class JBInsets extends Insets {
    public JBInsets(int size) { this(size, size, size, size); }
    public JBInsets(int top, int left, int bottom, int right) { super(top, left, bottom, right); }
}
