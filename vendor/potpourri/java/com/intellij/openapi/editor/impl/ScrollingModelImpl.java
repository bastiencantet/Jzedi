package com.intellij.openapi.editor.impl;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.event.VisibleAreaEvent;
import com.intellij.openapi.editor.event.VisibleAreaListener;
import com.intellij.openapi.editor.ex.ScrollingModelEx;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JScrollPane;
import javax.swing.event.ChangeListener;

public final class ScrollingModelImpl implements ScrollingModelEx {
    private final EditorImpl editor;
    private final JScrollPane scroll;
    private final EditorComponentImpl text;
    private final List<VisibleAreaListener> listeners = new ArrayList<>();
    private final ChangeListener viewportListener = event -> viewportChanged();
    private Rectangle previous;

    ScrollingModelImpl(EditorImpl editor) {
        this.editor = editor;
        scroll = editor.getScrollPane();
        text = editor.getContentComponent();
        scroll.getViewport().addChangeListener(viewportListener);
    }

    public boolean isAnimationEnabled() { return false; }

    public Rectangle getVisibleArea() { return scroll.getViewport().getViewRect(); }
    public int getVerticalScrollOffset() { return scroll.getViewport().getViewPosition().y; }
    public void scrollVertically(int offset) { scroll.getVerticalScrollBar().setValue(offset); }
    public void disableAnimation() { /* Swing scrolls synchronously. */ }
    public void enableAnimation() { /* Swing scrolls synchronously. */ }

    public void addVisibleAreaListener(VisibleAreaListener listener) {
        listeners.add(listener);
    }

    private void viewportChanged() {
        var current = getVisibleArea();
        var change = new VisibleAreaEvent(editor, previous, current);
        previous = current;
        // A view resize can change the visible content without moving the viewport rectangle.
        ReadAction.runBlocking(() -> List.copyOf(listeners).forEach(listener -> listener.visibleAreaChanged(change)));
    }

    void detach() {
        scroll.getViewport().removeChangeListener(viewportListener);
        listeners.clear();
    }

    public void scrollToCaret(ScrollType type) {
        try {
            var bounds = text.modelToView2D(text.getCaretPosition());
            if (bounds != null) text.scrollRectToVisible(bounds.getBounds());
        } catch (javax.swing.text.BadLocationException error) { throw new IllegalStateException(error); }
    }
}
