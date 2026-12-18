package com.intellij.openapi.vcs.changes.issueLinks;

import com.intellij.ui.ClickListener;
import com.intellij.ui.SimpleColoredComponent;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionListener;
import javax.swing.SwingUtilities;

public abstract class LinkMouseListenerBase<T> extends ClickListener implements MouseMotionListener {
    private final MouseAdapter exit = new MouseAdapter() {
        @Override public void mouseExited(MouseEvent event) {
            event.getComponent().setCursor(Cursor.getDefaultCursor());
        }
    };

    protected abstract T getTagAt(MouseEvent event);

    public static void installSingleTagOn(SimpleColoredComponent component) {
        new LinkMouseListenerBase<Object>() {
            @Override protected Object getTagAt(MouseEvent event) {
                return component.getFragmentTagAt(event.getX());
            }

            @Override @SuppressWarnings("unchecked")
            protected void handleTagClick(Object tag, MouseEvent event) {
                if (tag instanceof com.intellij.util.Consumer<?> consumer)
                    ((com.intellij.util.Consumer<MouseEvent>) consumer).consume(event);
                else if (tag instanceof java.util.function.Consumer<?> consumer)
                    ((java.util.function.Consumer<MouseEvent>) consumer).accept(event);
                else super.handleTagClick(tag, event);
            }
        }.installOn(component);
    }

    @Override public boolean onClick(MouseEvent event, int clickCount) {
        if (SwingUtilities.isLeftMouseButton(event)) handleTagClick(getTagAt(event), event);
        return false;
    }

    protected void handleTagClick(T tag, MouseEvent event) {
        if (tag instanceof Runnable action) action.run();
    }

    @Override public void installOn(Component component, boolean allowDrag) {
        super.installOn(component, allowDrag);
        component.addMouseListener(exit);
        component.addMouseMotionListener(this);
    }

    @Override public void uninstall(Component component) {
        super.uninstall(component);
        component.removeMouseListener(exit);
        component.removeMouseMotionListener(this);
    }

    @Override public void mouseDragged(MouseEvent event) {}

    @Override public void mouseMoved(MouseEvent event) {
        if (event.getComponent() != null) {
            event.getComponent().setCursor(getTagAt(event) != null
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
        }
    }
}
