package com.intellij.ui;

import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;

public abstract class DoubleClickListener extends ClickListener {
    @Override public final boolean onClick(MouseEvent event, int clickCount) {
        return clickCount == 2 && SwingUtilities.isLeftMouseButton(event) && onDoubleClick(event);
    }

    protected abstract boolean onDoubleClick(MouseEvent event);
}
