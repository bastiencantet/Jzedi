package com.intellij.openapi.editor.event;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import java.util.EventObject;

public final class EditorFactoryEvent extends EventObject {
    private final Editor editor;

    public EditorFactoryEvent(EditorFactory factory, Editor editor) {
        super(factory);
        this.editor = editor;
    }

    public EditorFactory getFactory() { return (EditorFactory) getSource(); }
    public Editor getEditor() { return editor; }
}
