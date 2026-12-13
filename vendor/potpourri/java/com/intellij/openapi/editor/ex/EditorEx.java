package com.intellij.openapi.editor.ex;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorColorsScheme;

public interface EditorEx extends Editor {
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
