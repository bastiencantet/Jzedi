package com.intellij.util.ui;

import java.awt.Insets;
import javax.swing.border.EmptyBorder;

public class JBEmptyBorder extends EmptyBorder {
    public JBEmptyBorder(int top, int left, int bottom, int right) { super(top, left, bottom, right); }
    public JBEmptyBorder(Insets insets) { super(insets); }
    public JBEmptyBorder(int size) { this(size, size, size, size); }
    public JBEmptyBorder(int vertical, int horizontal) { this(vertical, horizontal, vertical, horizontal); }
}
