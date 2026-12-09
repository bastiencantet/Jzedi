package com.intellij.openapi.editor;

public final class CaretState {
    private final LogicalPosition position, start, end;
    public CaretState(LogicalPosition position, LogicalPosition start, LogicalPosition end) {
        this.position = position;
        this.start = start;
        this.end = end;
    }
    public LogicalPosition getCaretPosition() { return position; }
    public LogicalPosition getSelectionStart() { return start; }
    public LogicalPosition getSelectionEnd() { return end; }
}
