package com.intellij.ui;

import javax.swing.SwingConstants;

public enum SeparatorOrientation {
    HORIZONTAL(SwingConstants.HORIZONTAL),
    VERTICAL(SwingConstants.VERTICAL);

    final int swingOrientation;

    SeparatorOrientation(int swingOrientation) {
        this.swingOrientation = swingOrientation;
    }
}
