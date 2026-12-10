package com.intellij.execution.impl;

import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;

public final class EditorHyperlinkSupport {
    public static final Key<HyperlinkInfo> HYPERLINK = Key.create("bridge.console.hyperlink");
    private final Editor editor;

    public EditorHyperlinkSupport(Editor editor, Project project) { this.editor = editor; }

    public RangeHighlighter createHyperlink(int start, int end, TextAttributes attributes, HyperlinkInfo hyperlink) {
        var range = editor.getMarkupModel().addRangeHighlighter(start, end, 5900, attributes, HighlighterTargetArea.EXACT_RANGE);
        range.putUserData(HYPERLINK, hyperlink);
        return range;
    }
}
