package com.intellij.formatting;

public class ChildAttributes {
    public static final ChildAttributes DELEGATE_TO_PREV_CHILD = new ChildAttributes(null, null);
    public static final ChildAttributes DELEGATE_TO_NEXT_CHILD = new ChildAttributes(null, null);
    private final Indent indent;
    private final Alignment alignment;
    public ChildAttributes(Indent indent, Alignment alignment) { this.indent = indent; this.alignment = alignment; }
    public Indent getChildIndent() { return indent; }
    public Alignment getAlignment() { return alignment; }
}
