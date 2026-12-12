package com.intellij.codeInsight.highlighting;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.impl.EditorImpl;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.Project;
import java.util.Collection;
import java.util.Objects;

/** Transient range markup for an editor hosted by the bridge. */
public final class HighlightManager {
    public static final int HIDE_BY_ESCAPE = 1;
    public static final int HIDE_BY_ANY_KEY = 2;
    public static final int HIDE_BY_TEXT_CHANGE = 4;
    private static final int OCCURRENCE_LAYER = 5999;

    private final Project project;

    private HighlightManager(Project project) {
        this.project = project;
    }

    public static HighlightManager getInstance(Project project) {
        return Objects.requireNonNull(project).getService(HighlightManager.class);
    }

    public void addRangeHighlight(Editor editor, int start, int end, TextAttributes attributes,
                                  boolean hideByTextChange, Collection<? super RangeHighlighter> results) {
        addRangeHighlight(editor, start, end, attributes, hideByTextChange, false, results);
    }

    public void addRangeHighlight(Editor editor, int start, int end, TextAttributes attributes,
                                  boolean hideByTextChange, boolean hideByAnyKey,
                                  Collection<? super RangeHighlighter> results) {
        if (!(editor instanceof EditorImpl hosted))
            throw new UnsupportedOperationException("Transient highlights require a hosted editor");
        if (hosted.getProject() != project || hosted.isDisposed() || project.isDisposed())
            throw new IllegalArgumentException("Expected a live editor in the current project");
        var range = hosted.getMarkupModel().addRangeHighlighter(start, end, OCCURRENCE_LAYER,
                Objects.requireNonNull(attributes), HighlighterTargetArea.EXACT_RANGE);
        try {
            hosted.getRangeHighlights().track(range, hideByTextChange, hideByAnyKey);
            if (results != null && !results.add(range)) hosted.getRangeHighlights().remove(range);
        } catch (RuntimeException | Error failure) {
            hosted.getRangeHighlights().remove(range);
            if (range.isValid()) range.dispose();
            throw failure;
        }
    }

    public boolean removeSegmentHighlighter(Editor editor, RangeHighlighter range) {
        return editor instanceof EditorImpl hosted && hosted.getProject() == project
                && hosted.getRangeHighlights().remove(Objects.requireNonNull(range));
    }
}
