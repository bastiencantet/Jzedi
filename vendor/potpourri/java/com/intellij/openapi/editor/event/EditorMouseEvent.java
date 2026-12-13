package com.intellij.openapi.editor.event;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.VisualPosition;
import java.awt.event.MouseEvent;
import java.util.Objects;

public class EditorMouseEvent extends java.util.EventObject {
    private final MouseEvent event;
    private final EditorMouseEventArea area;
    private final LogicalPosition position;
    private final int offset;
    private final VisualPosition visual;
    private final boolean overText;

    public EditorMouseEvent(Editor editor, MouseEvent event, EditorMouseEventArea area) {
        super(editor);
        this.event = Objects.requireNonNull(event);
        this.area = area;
        position = editor.xyToLogicalPosition(event.getPoint());
        offset = editor.logicalPositionToOffset(position);
        visual = editor.logicalToVisualPosition(position);
        overText = position.line < editor.getDocument().getLineCount()
                && offset < editor.getDocument().getLineEndOffset(position.line);
    }

    public Editor getEditor() { return (Editor)getSource(); }
    public MouseEvent getMouseEvent() { return event; }
    public EditorMouseEventArea getArea() { return area; }
    public void consume() { event.consume(); }
    public boolean isConsumed() { return event.isConsumed(); }
    public int getOffset() { return offset; }
    public LogicalPosition getLogicalPosition() { return position; }
    public VisualPosition getVisualPosition() { return visual; }
    public boolean isOverText() { return overText; }
}
