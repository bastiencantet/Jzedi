package com.intellij.openapi.editor.event;

import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.LogicalPosition;
import java.util.Objects;

public class CaretEvent extends java.util.EventObject {
    private final Caret caret;
    private final LogicalPosition oldPosition;
    private final LogicalPosition newPosition;

    public CaretEvent(Caret caret, LogicalPosition oldPosition, LogicalPosition newPosition) {
        super(caret.getEditor());
        this.caret = caret;
        this.oldPosition = Objects.requireNonNull(oldPosition);
        this.newPosition = Objects.requireNonNull(newPosition);
    }

    public Editor getEditor() { return (Editor)getSource(); }
    public Caret getCaret() { return caret; }
    public LogicalPosition getOldPosition() { return oldPosition; }
    public LogicalPosition getNewPosition() { return newPosition; }
}
