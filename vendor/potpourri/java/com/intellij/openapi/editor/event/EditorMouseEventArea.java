package com.intellij.openapi.editor.event;

public final class EditorMouseEventArea {
    public static final EditorMouseEventArea EDITING_AREA = new EditorMouseEventArea("EDITING_AREA");
    public static final EditorMouseEventArea LINE_NUMBERS_AREA = new EditorMouseEventArea("LINE_NUMBERS_AREA");
    public static final EditorMouseEventArea ANNOTATIONS_AREA = new EditorMouseEventArea("ANNOTATIONS_AREA");
    public static final EditorMouseEventArea LINE_MARKERS_AREA = new EditorMouseEventArea("LINE_MARKERS_AREA");
    public static final EditorMouseEventArea FOLDING_OUTLINE_AREA = new EditorMouseEventArea("FOLDING_OUTLINE_AREA");

    private final String name;
    private EditorMouseEventArea(String name) { this.name = name; }
    @Override public String toString() { return name; }
}
