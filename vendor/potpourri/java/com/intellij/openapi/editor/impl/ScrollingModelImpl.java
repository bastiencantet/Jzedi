package com.intellij.openapi.editor.impl;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.event.VisibleAreaEvent;
import com.intellij.openapi.editor.event.VisibleAreaListener;
import com.intellij.openapi.editor.ex.ScrollingModelEx;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;

public final class ScrollingModelImpl implements ScrollingModelEx {
    private final Application application = ApplicationManager.getApplication();
    private final EditorImpl editor;
    private final JScrollPane scroll;
    private final EditorComponentImpl text;
    private final List<VisibleAreaListener> listeners = new ArrayList<>();
    private final ChangeListener viewportListener = event -> viewportChanged();
    private final Runnable contentResetListener = this::contentReset;
    private Rectangle previous;
    private boolean refreshPending;

    ScrollingModelImpl(EditorImpl editor) {
        this.editor = editor;
        scroll = editor.getScrollPane();
        text = editor.getContentComponent();
        scroll.getViewport().addChangeListener(viewportListener);
    }

    void attach(PreviewDocument document) { document.addContentResetListener(contentResetListener); }

    private void contentReset() {
        if (!SwingUtilities.isEventDispatchThread()) {
            application.invokeLater(this::contentReset);
            return;
        }
        if (editor.isDisposed() || refreshPending || getVisibleArea().isEmpty()) return;
        refreshPending = true;
        // A whole-document reload can replace the content under an unchanged viewport.
        application.invokeLater(() -> {
            refreshPending = false;
            if (!editor.isDisposed() && !getVisibleArea().isEmpty()) viewportChanged();
        });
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
        application.runReadAction(() -> List.copyOf(listeners).forEach(listener -> listener.visibleAreaChanged(change)));
    }

    void detach(PreviewDocument document) {
        document.removeContentResetListener(contentResetListener);
        scroll.getViewport().removeChangeListener(viewportListener);
        listeners.clear();
    }

    public void scrollToCaret(ScrollType type) {
        scrollTo(editor.getCaretModel().getLogicalPosition(), type);
    }

    @Override public void scrollTo(com.intellij.openapi.editor.LogicalPosition position, ScrollType type) {
        try {
            var bounds = text.modelToView2D(editor.logicalPositionToOffset(position));
            if (bounds == null) return;
            var target = bounds.getBounds();
            var visible = getVisibleArea();
            if (visible.height > target.height && (type == ScrollType.CENTER
                    || type == ScrollType.CENTER_UP || type == ScrollType.CENTER_DOWN)) {
                int centered = Math.max(0, target.y - (visible.height - target.height) / 2);
                boolean inView = target.y >= visible.y
                        && target.y + target.height <= visible.y + visible.height;
                boolean keep = inView && ((type == ScrollType.CENTER_UP && visible.y <= centered)
                        || (type == ScrollType.CENTER_DOWN && visible.y >= centered));
                target.y = keep ? visible.y : centered;
                target.height = visible.height;
            }
            text.scrollRectToVisible(target);
        } catch (javax.swing.text.BadLocationException error) { throw new IllegalStateException(error); }
    }
}
