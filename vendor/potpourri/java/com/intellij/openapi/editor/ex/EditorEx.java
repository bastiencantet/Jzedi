package com.intellij.openapi.editor.ex;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import java.awt.Color;
import java.awt.Dimension;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;

public interface EditorEx extends Editor {
    @Override default FoldingModelEx getFoldingModel() { return com.intellij.openapi.editor.impl.EditorFolding.get(this); }
    default void setHighlighter(com.intellij.openapi.editor.highlighter.EditorHighlighter highlighter) {
        com.intellij.openapi.editor.impl.EditorHighlighterSupport.attach(this, highlighter);
    }
    void setColorsScheme(EditorColorsScheme scheme);
    boolean isRendererMode();
    void setRendererMode(boolean value);
    default void setViewer(boolean viewer) {
        if (viewer != isViewer()) throw new UnsupportedOperationException("The editor's viewer mode is fixed");
    }

    default void setPermanentHeaderComponent(javax.swing.JComponent header) { setHeaderComponent(header); }

    @Override default MarkupModelEx getMarkupModel() {
        return (MarkupModelEx) Editor.super.getMarkupModel();
    }

    default JScrollPane getScrollPane() { throw new UnsupportedOperationException("This editor has no scroll pane"); }
    default EditorGutterComponentEx getGutterComponentEx() {
        throw new UnsupportedOperationException("This editor has no gutter");
    }

    default void setVerticalScrollbarVisible(boolean visible) {
        getScrollPane().setVerticalScrollBarPolicy(visible
                ? ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS : ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
    }
    default void setHorizontalScrollbarVisible(boolean visible) {
        getScrollPane().setHorizontalScrollBarPolicy(visible
                ? ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS : ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    }

    default Color getBackgroundColor() { return getContentComponent().getBackground(); }
    default void setBackgroundColor(Color color) { getContentComponent().setBackground(color); }
    default Dimension getContentSize() { return getContentComponent().getPreferredSize(); }
    default void repaint(int start, int end) { getContentComponent().repaint(); }
    default void reinitSettings() { setColorsScheme(getColorsScheme()); }

    @Override DocumentEx getDocument();
    @Override ScrollingModelEx getScrollingModel();
}
