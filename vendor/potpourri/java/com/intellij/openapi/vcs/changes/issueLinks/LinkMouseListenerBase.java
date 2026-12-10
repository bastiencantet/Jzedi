package com.intellij.openapi.vcs.changes.issueLinks;

import com.intellij.ui.SimpleColoredComponent;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;

public abstract class LinkMouseListenerBase<T> extends MouseAdapter {
    protected abstract T getTagAt(MouseEvent event);

    public void installSingleTagOn(SimpleColoredComponent component) { installOn(component); }

    public void installOn(Component component) {
        component.addMouseListener(this);
        component.addMouseMotionListener(this);
    }

    @Override public void mouseMoved(MouseEvent event) {
        if (event.getComponent() == null) return;
        event.getComponent().setCursor(getTagAt(event) instanceof Runnable
            ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
    }

    @Override public void mouseExited(MouseEvent event) {
        if (event.getComponent() != null) event.getComponent().setCursor(Cursor.getDefaultCursor());
    }

    @Override public void mouseClicked(MouseEvent event) {
        if (event.getClickCount() == 1 && SwingUtilities.isLeftMouseButton(event)
                && getTagAt(event) instanceof Runnable action) {
            action.run();
            event.consume();
        }
    }
}
