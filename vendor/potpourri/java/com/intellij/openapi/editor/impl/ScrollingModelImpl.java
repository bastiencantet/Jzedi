package com.intellij.openapi.editor.impl;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.event.VisibleAreaEvent;
import com.intellij.openapi.editor.event.VisibleAreaListener;
import com.intellij.openapi.editor.ex.ScrollingModelEx;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;

public final class ScrollingModelImpl implements ScrollingModelEx {
    private record ViewportGeometry(Rectangle area, Dimension viewSize) {}

    private static final boolean TRACE = Boolean.getBoolean("potpourri.diagnostics.visibleArea");
    private static final AtomicInteger traceEvents = new AtomicInteger();
    private static final boolean TRACE_ORIGINS = Boolean.getBoolean("potpourri.diagnostics.visibleAreaOrigins");
    private static final AtomicInteger traceOrigins = new AtomicInteger();
    private static final int MAX_VIEWPORT_DIAGNOSTIC_BYTES = 4096;

    private final Application application = ApplicationManager.getApplication();
    private final EditorImpl editor;
    private final JScrollPane scroll;
    private final EditorComponentImpl text;
    private final List<VisibleAreaListener> listeners = new ArrayList<>();
    private final ChangeListener viewportListener = event -> viewportChanged();
    private final Runnable contentResetListener = this::contentReset;
    private ViewportGeometry previous;
    private ViewportGeometry initialPlacement;
    private boolean refreshPending;
    private boolean updatingDetachedViewport;

    ScrollingModelImpl(EditorImpl editor) {
        this.editor = editor;
        scroll = editor.getScrollPane();
        text = editor.getContentComponent();
        scroll.getViewport().addChangeListener(viewportListener);
    }

    void attach(PreviewDocument document) { document.addContentResetListener(contentResetListener); }

    private void contentReset() {
        if (TRACE_ORIGINS) traceOrigin("reset", null, -1);
        if (!SwingUtilities.isEventDispatchThread()) {
            application.invokeLater(this::contentReset);
            return;
        }
        if (editor.isDisposed() || listeners.isEmpty() || refreshPending || visibleArea().isEmpty()) return;
        refreshPending = true;
        // Recheck layout after a reload without turning a document edit into a scroll event.
        application.invokeLater(() -> {
            if (!refreshPending) return;
            refreshPending = false;
            if (editor.isDisposed() || visibleArea().isEmpty()) return;
            if (scroll.isShowing()) {
                viewportChanged("document-reset-layout");
            } else {
                // A detached editor has no Swing validation root to lay out a new document size.
                updateDetachedViewport("document-reset-layout", false, () -> {
                    scroll.getViewport().doLayout();
                    // Loading the first page changes the scroll range, not the visible rectangle.
                    // Keep the unpublished placement current until a real viewport change occurs.
                    if (initialPlacement != null && previous == null && editor.isViewer()
                            && initialPlacement.area().equals(visibleArea())) {
                        initialPlacement = geometry();
                    }
                });
            }
        });
    }

    public boolean isAnimationEnabled() { return false; }

    public Rectangle getVisibleArea() {
        var area = visibleArea();
        traceOrigin("read", null, area.y);
        return area;
    }

    private Rectangle visibleArea() { return scroll.getViewport().getViewRect(); }
    public int getVerticalScrollOffset() { return scroll.getViewport().getViewPosition().y; }
    public void scrollVertically(int offset) {
        if (editor.isDisposed()) return;
        traceRequest("vertical", offset);
        traceOrigin("scroll", null, offset);
        var viewport = scroll.getViewport();
        if (scroll.isShowing() || visibleArea().isEmpty()) {
            scroll.getVerticalScrollBar().setValue(offset);
            return;
        }

        // Without a Swing validation root, document growth can leave the scrollbar
        // range at the old page size. Finish layout and the requested scroll together.
        updateDetachedViewport("detached-scroll", false, () -> {
            viewport.doLayout();
            var position = viewport.getViewPosition();
            int lastOffset = Math.max(0, viewport.getViewSize().height - viewport.getExtentSize().height);
            position.y = Math.max(0, Math.min(offset, lastOffset));
            viewport.setViewPosition(position);
        });
    }

    void layoutDetachedViewport(Runnable update) {
        updateDetachedViewport("detached-layout", true, update);
    }

    private void updateDetachedViewport(String cause, boolean initialLayout, Runnable update) {
        boolean nested = updatingDetachedViewport;
        updatingDetachedViewport = true;
        try {
            update.run();
        } finally {
            updatingDetachedViewport = nested;
            if (!nested) viewportChanged(cause, initialLayout);
        }
    }

    public void disableAnimation() { /* Swing scrolls synchronously. */ }
    public void enableAnimation() { /* Swing scrolls synchronously. */ }

    public void addVisibleAreaListener(VisibleAreaListener listener) {
        if (listeners.isEmpty() && !visibleArea().isEmpty()) previous = geometry();
        listeners.add(listener);
        if (TRACE_ORIGINS) traceOrigin("register", listener, visibleArea().y);
    }

    private ViewportGeometry geometry() {
        return new ViewportGeometry(visibleArea(), new Dimension(scroll.getViewport().getViewSize()));
    }

    private void viewportChanged() { viewportChanged("geometry"); }

    private void viewportChanged(String cause) { viewportChanged(cause, false); }

    private void viewportChanged(String cause, boolean initialLayout) {
        if (editor.isDisposed() || updatingDetachedViewport || listeners.isEmpty()) return;
        var current = geometry();
        var baseline = previous == null ? initialPlacement : previous;
        if (current.equals(baseline)
                || (current.area().isEmpty() && (baseline == null || baseline.area().isEmpty()))) return;
        if (initialLayout && baseline == null && editor.isViewer() && editor.getDocument().getTextLength() == 0
                && current.area().y == 0
                && text.getFontMetrics(text.getFont()).getHeight() < current.area().height * 2L / 3) {
            // The first viewport placement of an empty viewer would clamp the
            // initial margin adjustment to zero. It is not a scroll observation.
            initialPlacement = current;
            traceOrigin("initial-placement", null, 0);
            return;
        }
        // A size change can affect what the editor shows even when the visible rectangle stays fixed.
        if (!current.area().isEmpty()) refreshPending = false;
        publishViewport(current, cause);
    }

    private void publishViewport(ViewportGeometry current, String cause) {
        var old = previous == null ? null : previous.area();
        var change = new VisibleAreaEvent(editor, old, current.area());
        previous = current;
        initialPlacement = null;
        if (traceAllowed()) {
            var area = current.area();
            var size = current.viewSize();
            writeViewportDiagnostic("VISIBLE_AREA at_ms=%d editor=%x cause=%s area=%d,%d,%d,%d view=%d,%d revision=%d%n",
                System.currentTimeMillis(), System.identityHashCode(this), cause,
                area.x, area.y, area.width, area.height, size.width, size.height,
                editor.getDocument().getModificationStamp());
        }
        application.runReadAction(() -> List.copyOf(listeners).forEach(listener -> {
            traceOrigin("deliver", listener, current.area().y);
            listener.visibleAreaChanged(change);
        }));
    }

    private void traceOrigin(String operation, VisibleAreaListener listener, int y) {
        if (!TRACE_ORIGINS || traceOrigins.get() >= 128) return;
        int sequence = traceOrigins.incrementAndGet();
        if (sequence > 128) return;
        long at = System.currentTimeMillis();
        var document = editor.getDocument();
        String callers = StackWalker.getInstance().walk(frames -> frames
                .filter(frame -> !frame.getClassName().equals(ScrollingModelImpl.class.getName()))
                .limit(10)
                .map(frame -> frame.getClassName().split("/", 2)[0] + "#" + frame.getMethodName())
                .collect(Collectors.joining(",")));
        writeViewportDiagnostic("VIEWPORT_ORIGIN at_ms=%d seq=%d editor=%x document=%x listener=%x "
                        + "operation=%s count=%d y=%d revision=%d edt=%b callers=%s%n",
                at, sequence, System.identityHashCode(this), System.identityHashCode(document),
                System.identityHashCode(listener), operation, listeners.size(), y,
                document.getModificationStamp(), SwingUtilities.isEventDispatchThread(), callers);
    }

    static void writeViewportDiagnostic(String format, Object... fields) {
        // Format before touching the stderr shared with the VM method tracer.
        byte[] record = String.format(Locale.ROOT, format, fields).getBytes(StandardCharsets.UTF_8);
        if (record.length <= MAX_VIEWPORT_DIAGNOSTIC_BYTES) {
            System.err.write(record, 0, record.length);
        }
    }

    private static boolean traceAllowed() {
        return TRACE && traceEvents.get() < 96 && traceEvents.incrementAndGet() <= 96;
    }

    void traceRequest(String cause, int y) {
        if (traceAllowed()) {
            writeViewportDiagnostic("VIEWPORT_REQUEST at_ms=%d editor=%x cause=%s y=%d revision=%d%n",
                System.currentTimeMillis(), System.identityHashCode(this), cause, y,
                editor.getDocument().getModificationStamp());
        }
    }

    void detach(PreviewDocument document) {
        if (TRACE_ORIGINS) traceOrigin("detach", null, visibleArea().y);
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
            var visible = visibleArea();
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
