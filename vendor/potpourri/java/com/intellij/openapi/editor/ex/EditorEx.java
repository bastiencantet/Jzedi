package com.intellij.openapi.editor.ex;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorColorsScheme;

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

    @Override DocumentEx getDocument();
    @Override ScrollingModelEx getScrollingModel();
}
