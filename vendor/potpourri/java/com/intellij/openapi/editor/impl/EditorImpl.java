package com.intellij.openapi.editor.impl;

import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.colors.*;
import com.intellij.openapi.editor.event.*;
import com.intellij.openapi.editor.ex.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.*;
import javax.swing.text.DefaultCaret;

public final class EditorImpl extends UserDataHolderBase implements EditorEx {
    private final ClassLoader editorOwner = potpourri.WindowPool.pluginCallerLoader();
    private final PreviewDocument document;
    private final Project project;
    private final VirtualFile file;
    private final EditorComponentImpl text = new EditorComponentImpl();
    private final JPanel component = new JPanel(new java.awt.BorderLayout());
    private final EditorScrollPane scroll = new EditorScrollPane();
    private final EditorSettings settings = new PreviewSettings(text::setLineWrap,
            value -> text.getCaret().setBlinkRate(value ? 500 : 0));
    private final EditorRangeHighlights rangeHighlights;
    private JComponent header;
    private JComponent permanentHeader;
    private final EditorGutterComponentEx gutter = new EditorGutterComponentEx();
    private boolean viewer;
    private boolean rendererMode;
    private boolean disposed;
    private final Runnable writableChanged = () -> {
        if (SwingUtilities.isEventDispatchThread()) updateEditability();
        else SwingUtilities.invokeLater(this::updateEditability);
    };
    private EditorColorsScheme scheme;
    private final List<CaretListener> caretListeners = new ArrayList<>();
    private final List<EditorMouseMotionListener> motionListeners = new ArrayList<>();
    private LogicalPosition previousPosition;
    private final javax.swing.event.CaretListener caretObserver = event -> caretMoved();
    private final MouseMotionAdapter motionObserver = new MouseMotionAdapter() {
        @Override public void mouseMoved(MouseEvent event) { motion(event, false); }
        @Override public void mouseDragged(MouseEvent event) { motion(event, true); }
    };

    public EditorImpl(PreviewDocument document, Project project, boolean viewer) {
        this(document, project, null, viewer);
    }

    public EditorImpl(PreviewDocument document, Project project, VirtualFile file, boolean viewer) {
        this.document = document;
        this.project = project;
        this.file = file;
        component.add(scroll);
        text.setDocument(document.model);
        var swingCaret = new PreviewCaret();
        swingCaret.setBlinkRate(text.getCaret().getBlinkRate());
        text.setCaret(swingCaret);
        rangeHighlights = new EditorRangeHighlights(text);
        scrolling.attach(document);
        setViewer(viewer);
        document.addWritableListener(writableChanged);
        DocumentMarkupModel.forDocument(document, project, true);
        bindTemplateNavigation(java.awt.event.KeyEvent.VK_TAB, 0);
        bindTemplateNavigation(java.awt.event.KeyEvent.VK_TAB, java.awt.event.InputEvent.SHIFT_DOWN_MASK);
        bindTemplateNavigation(java.awt.event.KeyEvent.VK_ESCAPE, 0);
        setColorsScheme(EditorColorsManager.getInstance().getGlobalScheme());
    }

    private void bindTemplateNavigation(int key, int modifiers) {
        var keys = text.getInputMap(JComponent.WHEN_FOCUSED);
        var actions = text.getActionMap();
        var stroke = KeyStroke.getKeyStroke(key, modifiers);
        var original = keys.get(stroke);
        if (original == null) return;
        String actionKey = "bridge.template." + key + "." + modifiers;
        keys.put(stroke, actionKey);
        actions.put(actionKey, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                var thread = Thread.currentThread();
                var previous = thread.getContextClassLoader();
                thread.setContextClassLoader(editorOwner);
                try {
                    if (com.intellij.codeInsight.template.impl.TemplateManagerImpl.handleNavigation(EditorImpl.this, key, modifiers != 0)) return;
                    if (project != null && !project.isDisposed() && key == java.awt.event.KeyEvent.VK_TAB && modifiers == 0
                            && com.intellij.codeInsight.template.TemplateManager.getInstance(project).startTemplate(EditorImpl.this, '\t')) return;
                } finally { thread.setContextClassLoader(previous); }
                var fallback = actions.get(original);
                if (fallback != null && fallback.isEnabled()) fallback.actionPerformed(event);
            }
        });
    }

    public final class EditorScrollPane extends JScrollPane {
        private EditorScrollPane() { super(EditorImpl.this.text); }

        public void layoutDetachedViewport(int width, int height) {
            // The host lays out both the scroll pane and its viewport in one operation.
            scrolling.layoutDetachedViewport(() -> {
                setSize(width, height);
                doLayout();
                getViewport().doLayout();
            });
        }
    }

    public DocumentEx getDocument() { return document; }
    public Project getProject() { return project; }
    public VirtualFile getVirtualFile() { return file; }
    public JComponent getComponent() { return component; }
    public EditorComponentImpl getContentComponent() { return text; }
    @Override public JScrollPane getScrollPane() { return scroll; }
    @Override public EditorGutterComponentEx getGutterComponentEx() { return gutter; }
    @Override public void setViewer(boolean value) {
        viewer = value;
        updateEditability();
    }
    @Override public boolean isRendererMode() { return rendererMode; }
    @Override public void setRendererMode(boolean value) {
        rendererMode = value;
        updateEditability();
    }

    private void updateEditability() {
        if (!disposed) text.setEditable(!isViewer() && document.isWritable());
    }

    @Override public JComponent getHeaderComponent() { return header == null ? permanentHeader : header; }
    @Override public void setHeaderComponent(JComponent header) {
        this.header = header;
        updateHeader();
    }

    @Override public void setPermanentHeaderComponent(JComponent header) {
        permanentHeader = header;
        updateHeader();
    }

    private void updateHeader() {
        var layout = (java.awt.BorderLayout)component.getLayout();
        var current = layout.getLayoutComponent(java.awt.BorderLayout.NORTH);
        var next = header == null ? permanentHeader : header;
        if (current == next) return;
        if (current != null) component.remove(current);
        if (next != null) component.add(next, java.awt.BorderLayout.NORTH);
        component.revalidate();
        component.repaint();
    }

    public EditorSettings getSettings() { return settings; }
    public EditorColorsScheme getColorsScheme() { return scheme; }
    public void setColorsScheme(EditorColorsScheme value) {
        scheme = Objects.requireNonNull(value);
        EditorHighlighterSupport.colorsChanged(this, value);
        text.setForeground(value.getDefaultForeground());
        text.setBackground(value.getDefaultBackground());
    }
    @Override public boolean isViewer() { return viewer || rendererMode; }
    public boolean isDisposed() { return disposed; }
    public EditorRangeHighlights getRangeHighlights() { return rangeHighlights; }
    public void release() {
        if (disposed) return;
        disposed = true;
        com.intellij.codeInsight.lookup.LookupManager.editorReleased(this);
        com.intellij.codeInsight.template.impl.TemplateManagerImpl.editorReleased(this);
        EditorHighlighterSupport.release(this);
        document.removeWritableListener(writableChanged);
        text.removeCaretListener(caretObserver);
        text.removeMouseMotionListener(motionObserver);
        motionListeners.clear();
        caretListeners.clear();
        for (var listener : component.getAncestorListeners()) component.removeAncestorListener(listener);
        rangeHighlights.release();
        scrolling.detach(document);
        text.setDocument(new javax.swing.text.PlainDocument());
        scroll.setViewportView(null);
        component.removeAll();
    }

    @Override public void addEditorMouseMotionListener(EditorMouseMotionListener listener) {
        if (disposed) throw new IllegalStateException("Editor already released");
        motionListeners.add(Objects.requireNonNull(listener));
        if (motionListeners.size() == 1) text.addMouseMotionListener(motionObserver);
    }
    @Override public void removeEditorMouseMotionListener(EditorMouseMotionListener listener) {
        motionListeners.remove(listener);
        if (motionListeners.isEmpty()) text.removeMouseMotionListener(motionObserver);
    }

    private void motion(MouseEvent input, boolean dragged) {
        var event = new EditorMouseEvent(this, input, EditorMouseEventArea.EDITING_AREA);
        for (var listener : List.copyOf(motionListeners)) {
            if (disposed || event.isConsumed()) break;
            if (dragged) listener.mouseDragged(event);
            else listener.mouseMoved(event);
        }
    }

    private void caretMoved() {
        if (disposed || caretListeners.isEmpty()) return;
        var next = caret.getLogicalPosition();
        if (next.equals(previousPosition)) return;
        var event = new CaretEvent(caret, previousPosition, next);
        previousPosition = next;
        for (var listener : List.copyOf(caretListeners)) {
            if (disposed) break;
            listener.caretPositionChanged(event);
        }
    }

    private final class PreviewCaret extends DefaultCaret {
        @Override protected void adjustVisibility(Rectangle target) {
            if (disposed || target == null) return;
            boolean mayScroll = !isViewer() || text.isFocusOwner();
            scrolling.traceRequest(mayScroll ? "caret" : "passive-viewer-caret", target.y);
            // Document edits may move the caret. An unfocused viewer keeps its viewport
            // until the editor controller issues a scroll or the Swing view takes focus.
            if (mayScroll) super.adjustVisibility(target);
        }
    }

    private final class Position extends UserDataHolderBase implements Caret {
        public Editor getEditor() { return EditorImpl.this; }
        public int getOffset() { return text.getCaretPosition(); }
        public int getLeadSelectionOffset() { return text.getCaret().getMark(); }
        public void moveToOffset(int offset) { text.setCaretPosition(offset); }
        public void setSelection(int start, int end) {
            text.setCaretPosition(start);
            text.moveCaretPosition(end);
        }
        public void removeSelection() { moveToOffset(getOffset()); }
        public void dispose() { removeSelection(); }
    }
    private final Position caret = new Position();
    private final CaretModel model = new CaretModel() {
        @Override public void addCaretListener(CaretListener listener) {
            if (disposed) throw new IllegalStateException("Editor already released");
            caretListeners.add(Objects.requireNonNull(listener));
            if (caretListeners.size() == 1) {
                previousPosition = caret.getLogicalPosition();
                text.addCaretListener(caretObserver);
            }
        }
        @Override public void removeCaretListener(CaretListener listener) {
            caretListeners.remove(listener);
            if (caretListeners.isEmpty()) text.removeCaretListener(caretObserver);
        }
        public Caret getPrimaryCaret() { return caret; }
        public List<Caret> getAllCarets() { return List.of(caret); }
        public boolean supportsMultipleCarets() { return false; }
        public int getMaxCaretCount() { return 1; }
        public boolean removeCaret(Caret ignored) { return false; }
        public void runForEachCaret(CaretAction action, boolean reverse) { action.perform(caret); }
        public void setCaretsAndSelections(List<? extends CaretState> states, boolean updateSystemSelection) {
            if (states.size() != 1) throw new IllegalArgumentException("Preview supports one caret");
            var state = states.get(0);
            int point = logicalPositionToOffset(state.getCaretPosition());
            if (state.getSelectionStart() == null || state.getSelectionEnd() == null) caret.moveToOffset(point);
            else {
                int start = logicalPositionToOffset(state.getSelectionStart());
                int end = logicalPositionToOffset(state.getSelectionEnd());
                if (point == start) caret.setSelection(end, start);
                else caret.setSelection(start, end);
            }
        }
    };
    public CaretModel getCaretModel() { return model; }
    @Override public LogicalPosition xyToLogicalPosition(Point point) {
        var last = offsetToXY(document.getTextLength());
        var metrics = text.getFontMetrics(text.getFont());
        int rowsBelowLast = (point.y - last.y) / metrics.getHeight();
        if (text.getWidth() > 0 && rowsBelowLast > 0) {
            // Swing clamps points below the last row to EOF. Editor coordinates can address blank rows.
            int column = Math.max(0, point.x - text.getInsets().left) / Math.max(1, metrics.charWidth(' '));
            return new LogicalPosition(document.getLineCount() - 1 + rowsBelowLast, column);
        }
        return offsetToLogicalPosition(Math.max(0, text.viewToModel2D(point)));
    }

    public Point offsetToXY(int offset) {
        try {
            var bounds = text.modelToView2D(offset);
            return bounds == null ? new Point() : bounds.getBounds().getLocation();
        } catch (javax.swing.text.BadLocationException error) {
            throw new IllegalArgumentException("Invalid editor offset: " + offset, error);
        }
    }

    public SelectionModel getSelectionModel() { return () -> this; }
    private final ScrollingModelImpl scrolling = new ScrollingModelImpl(this);
    public ScrollingModelEx getScrollingModel() { return scrolling; }
}
