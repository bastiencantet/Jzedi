package com.intellij.ui;

import com.intellij.openapi.ui.Splitter;

public class JBSplitter extends Splitter {
    public JBSplitter() { this(false); }
    public JBSplitter(boolean vertical) { this(vertical, 0.5f); }
    public JBSplitter(float proportion) { this(false, proportion); }
    public JBSplitter(boolean vertical, float proportion) { super(vertical, proportion); }
}
