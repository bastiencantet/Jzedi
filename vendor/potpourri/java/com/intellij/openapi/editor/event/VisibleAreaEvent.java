package com.intellij.openapi.editor.event;

import com.intellij.openapi.editor.Editor;
import java.awt.Rectangle;
import java.util.EventObject;

public final class VisibleAreaEvent extends EventObject {
    private final Rectangle previous;
    private final Rectangle current;

    public VisibleAreaEvent(Editor editor, Rectangle previous, Rectangle current) {
        super(editor);
        this.previous = previous == null ? null : new Rectangle(previous);
        this.current = new Rectangle(current);
    }

    public Editor getEditor() { return (Editor) getSource(); }
    public Rectangle getOldRectangle() { return previous == null ? null : new Rectangle(previous); }
    public Rectangle getNewRectangle() { return new Rectangle(current); }
}
