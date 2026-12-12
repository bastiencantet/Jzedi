package com.intellij.ui;

public class OnePixelSplitter extends JBSplitter {
    public OnePixelSplitter() { this(false); }
    public OnePixelSplitter(boolean vertical) { this(vertical, 0.5f); }
    public OnePixelSplitter(float proportion) { this(false, proportion); }

    public OnePixelSplitter(boolean vertical, float proportion) {
        super(vertical, proportion);
        setDividerSize(1);
    }
}
