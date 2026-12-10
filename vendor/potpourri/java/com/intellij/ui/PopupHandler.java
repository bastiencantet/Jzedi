package com.intellij.ui;

import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

public abstract class PopupHandler extends MouseAdapter {
    public abstract void invokePopup(Component component, int x, int y);

    @Override public void mousePressed(MouseEvent event) { openIfRequested(event); }
    @Override public void mouseReleased(MouseEvent event) { openIfRequested(event); }

    private void openIfRequested(MouseEvent event) {
        if (event.isPopupTrigger()) invokePopup(event.getComponent(), event.getX(), event.getY());
    }
}
