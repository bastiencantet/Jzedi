package com.intellij.openapi.editor.impl;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.event.VisibleAreaEvent;
import com.intellij.openapi.editor.event.VisibleAreaListener;
import com.intellij.openapi.editor.ex.ScrollingModelEx;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;

public final class ScrollingModelImpl implements ScrollingModelEx {
    private record ViewportGeometry(Rectangle area, Dimension viewSize) {}

    private static final boolean TRACE = Boolean.getBoolean("potpourri.diagnostics.visibleArea");
    private static final AtomicInteger traceEvents = new AtomicInteger();

    private final Application application = ApplicationManager.getApplication();
    private final EditorImpl editor;
    private final JScrollPane scroll;
    private final EditorComponentImpl text;
    private final List<VisibleAreaListener> listeners = new ArrayList<>();
    private final ChangeListener viewportListener = event -> viewportChanged();
    private final Runnable contentResetListener = this::contentReset;
    private ViewportGeometry previous;
    private boolean refreshPending;
    private boolean scrollingDetachedViewport;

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
        if (editor.isDisposed() || listeners.isEmpty() || refreshPending || getVisibleArea().isEmpty()) return;
        refreshPending = true;
        // Recheck layout after a reload without turning a document edit into a scroll event.
        application.invokeLater(() -> {
            if (!refreshPending) return;
            refreshPending = false;
            if (!editor.isDisposed() && !getVisibleArea().isEmpty())
                viewportChanged("document-reset-layout");
        });
    }

    public boolean isAnimationEnabled() { return false; }

    public Rectangle getVisibleArea() { return scroll.getViewport().getViewRect(); }
    public int getVerticalScrollOffset() { return scroll.getViewport().getViewPosition().y; }
    public void scrollVertically(int offset) {
        if (editor.isDisposed()) return;
        traceRequest("vertical", offset);
        var viewport = scroll.getViewport();
        if (scroll.isShowing() || getVisibleArea().isEmpty()) {
            scroll.getVerticalScrollBar().setValue(offset);
            return;
        }

        // Without a Swing validation root, document growth can leave the scrollbar
        // range at the old page size. Finish layout and the requested scroll together.
        boolean nested = scrollingDetachedViewport;
        scrollingDetachedViewport = true;
        try {
            viewport.doLayout();
            var position = viewport.getViewPosition();
            int lastOffset = Math.max(0, viewport.getViewSize().height - viewport.getExtentSize().height);
            position.y = Math.max(0, Math.min(offset, lastOffset));
            viewport.setViewPosition(position);
        } finally {
            scrollingDetachedViewport = nested;
            if (!nested) viewportChanged();
        }
    }
    public void disableAnimation() { /* Swing scrolls synchronously. */ }
    public void enableAnimation() { /* Swing scrolls synchronously. */ }

    public void addVisibleAreaListener(VisibleAreaListener listener) {
        if (listeners.isEmpty() && !getVisibleArea().isEmpty()) previous = geometry();
        listeners.add(listener);
    }

    private ViewportGeometry geometry() {
        return new ViewportGeometry(getVisibleArea(), new Dimension(scroll.getViewport().getViewSize()));
    }

    private void viewportChanged() { viewportChanged("geometry"); }

    private void viewportChanged(String cause) {
        if (editor.isDisposed() || scrollingDetachedViewport || listeners.isEmpty()) return;
        var current = geometry();
        if (current.equals(previous)
                || (current.area().isEmpty() && (previous == null || previous.area().isEmpty()))) return;
        // A size change can affect what the editor shows even when the visible rectangle stays fixed.
        if (!current.area().isEmpty()) refreshPending = false;
        publishViewport(current, cause);
    }

    private void publishViewport(ViewportGeometry current, String cause) {
        var old = previous == null ? null : previous.area();
        var change = new VisibleAreaEvent(editor, old, current.area());
        previous = current;
        if (traceAllowed()) {
            var area = current.area();
            var size = current.viewSize();
            System.err.printf("VISIBLE_AREA at_ms=%d editor=%x cause=%s area=%d,%d,%d,%d view=%d,%d revision=%d%n",
                System.currentTimeMillis(), System.identityHashCode(this), cause,
                area.x, area.y, area.width, area.height, size.width, size.height,
                editor.getDocument().getModificationStamp());
        }
        application.runReadAction(() -> List.copyOf(listeners).forEach(listener -> listener.visibleAreaChanged(change)));
    }

    private static boolean traceAllowed() {
        return TRACE && traceEvents.get() < 96 && traceEvents.incrementAndGet() <= 96;
    }

    void traceRequest(String cause, int y) {
        if (traceAllowed()) {
            System.err.printf("VIEWPORT_REQUEST at_ms=%d editor=%x cause=%s y=%d revision=%d%n",
                System.currentTimeMillis(), System.identityHashCode(this), cause, y,
                editor.getDocument().getModificationStamp());
        }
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
            traceRequest("editor-position", target.y);
            text.scrollRectToVisible(target);
        } catch (javax.swing.text.BadLocationException error) { throw new IllegalStateException(error); }
    }
}
