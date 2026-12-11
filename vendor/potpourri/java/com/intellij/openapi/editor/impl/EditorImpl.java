package com.intellij.openapi.editor.impl;

import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.colors.*;
import com.intellij.openapi.editor.ex.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import java.awt.Point;
import java.util.List;
import javax.swing.*;

public final class EditorImpl extends UserDataHolderBase implements EditorEx {
    private final PreviewDocument document;
    private final Project project;
    private final EditorComponentImpl text = new EditorComponentImpl();
    private final JPanel component = new JPanel(new java.awt.BorderLayout());
    private final JScrollPane scroll = new JScrollPane(text);
    private final EditorSettings settings = new PreviewSettings(text::setLineWrap,
            value -> text.getCaret().setBlinkRate(value ? 500 : 0));
    private JComponent header;
    private JComponent permanentHeader;
    private final EditorGutterComponentEx gutter = new EditorGutterComponentEx();
    private boolean viewer;
    private boolean disposed;
    private EditorColorsScheme scheme;

    public EditorImpl(PreviewDocument document, Project project, boolean viewer) {
        this.document = document;
        this.project = project;
        component.add(scroll);
        text.setDocument(document.model);
        setViewer(viewer);
        DocumentMarkupModel.forDocument(document, project, true);
        setColorsScheme(EditorColorsManager.getInstance().getGlobalScheme());
    }

    public DocumentEx getDocument() { return document; }
    public Project getProject() { return project; }
    public VirtualFile getVirtualFile() { return null; }
    public JComponent getComponent() { return component; }
    public EditorComponentImpl getContentComponent() { return text; }
    public JScrollPane getScrollPane() { return scroll; }
    public EditorGutterComponentEx getGutterComponentEx() { return gutter; }
    @Override public void setViewer(boolean value) {
        viewer = value;
        text.setEditable(!value);
    }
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
        scheme = value;
        text.setForeground(value.getDefaultForeground());
        text.setBackground(value.getDefaultBackground());
    }
    public boolean isViewer() { return viewer; }
    public boolean isDisposed() { return disposed; }
    public void release() {
        if (disposed) return;
        disposed = true;
        text.setDocument(new javax.swing.text.PlainDocument());
        scroll.setViewportView(null);
        component.removeAll();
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
    public LogicalPosition xyToLogicalPosition(Point point) {
        return offsetToLogicalPosition(Math.max(0, text.viewToModel2D(point)));
    }

    public SelectionModel getSelectionModel() { return () -> this; }
    private final ScrollingModelEx scrolling = new ScrollingModelEx() {
        public java.awt.Rectangle getVisibleArea() { return scroll.getViewport().getViewRect(); }
        public int getVerticalScrollOffset() { return scroll.getViewport().getViewPosition().y; }
        public void scrollVertically(int offset) { scroll.getVerticalScrollBar().setValue(offset); }
        public void disableAnimation() { /* Swing scrolls synchronously. */ }
        public void enableAnimation() { /* Swing scrolls synchronously. */ }

        public void addVisibleAreaListener(com.intellij.openapi.editor.event.VisibleAreaListener listener) {
            var viewport = scroll.getViewport();
            viewport.addChangeListener(new javax.swing.event.ChangeListener() {
                private java.awt.Rectangle previous = viewport.getViewRect();

                public void stateChanged(javax.swing.event.ChangeEvent event) {
                    var current = viewport.getViewRect();
                    if (current.equals(previous)) return;
                    var change = new com.intellij.openapi.editor.event.VisibleAreaEvent(EditorImpl.this, previous, current);
                    previous = current;
                    listener.visibleAreaChanged(change);
                }
            });
        }

        public void scrollToCaret(ScrollType type) {
            try {
                var bounds = text.modelToView2D(text.getCaretPosition());
                if (bounds != null) text.scrollRectToVisible(bounds.getBounds());
            } catch (javax.swing.text.BadLocationException error) { throw new IllegalStateException(error); }
        }
    };
    public ScrollingModelEx getScrollingModel() { return scrolling; }
}
