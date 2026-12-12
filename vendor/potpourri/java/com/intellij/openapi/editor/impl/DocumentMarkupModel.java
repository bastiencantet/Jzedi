package com.intellij.openapi.editor.impl;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.ex.MarkupModelEx;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.MarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolderBase;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import javax.swing.text.BadLocationException;
import javax.swing.text.Position;

public final class DocumentMarkupModel {
    private static final Key<Map<Project, MarkupModel>> MARKUP = Key.create("Document.markupModels");
    private DocumentMarkupModel() {}

    public static MarkupModel forDocument(Document document, Project project, boolean create) {
        synchronized (document) {
            var models = document.getUserData(MARKUP);
            if (models == null) {
                if (!create) return null;
                models = new IdentityHashMap<>();
                document.putUserData(MARKUP, models);
            }
            return create ? models.computeIfAbsent(project, ignored -> new Model(document)) : models.get(project);
        }
    }

    private static final class Model extends UserDataHolderBase implements MarkupModelEx {
        private final Document document;
        private final ArrayList<Range> ranges = new ArrayList<>();

        Model(Document document) { this.document = document; }

        @Override public Document getDocument() { return document; }

        private Position position(int offset) {
            if (!(document instanceof PreviewDocument preview)) return () -> offset;
            try {
                return preview.model.createPosition(offset);
            } catch (BadLocationException error) {
                throw new IllegalArgumentException(error);
            }
        }

        @Override public RangeHighlighter addRangeHighlighter(int start, int end, int layer,
                TextAttributes attributes, HighlighterTargetArea target) {
            Objects.checkFromToIndex(start, end, document.getTextLength());
            // Swing positions may acquire the document lock; listeners can remove markup during an edit.
            var range = new Range(position(start), position(end), layer, attributes, target);
            synchronized (this) {
                ranges.add(range);
            }
            return range;
        }

        @Override public synchronized RangeHighlighter[] getAllHighlighters() {
            return ranges.toArray(RangeHighlighter[]::new);
        }

        @Override public synchronized void removeHighlighter(RangeHighlighter highlighter) {
            if (highlighter instanceof Range range && ranges.remove(range)) range.valid = false;
        }

        @Override public synchronized void removeAllHighlighters() {
            for (var range : ranges) range.valid = false;
            ranges.clear();
        }

        private final class Range extends UserDataHolderBase implements RangeHighlighter {
            private final Position start;
            private final Position end;
            private final int layer;
            private final TextAttributes attributes;
            private final HighlighterTargetArea target;
            private volatile boolean valid = true;

            Range(Position start, Position end, int layer, TextAttributes attributes, HighlighterTargetArea target) {
                this.start = start;
                this.end = end;
                this.layer = layer;
                this.attributes = attributes;
                this.target = target;
            }
            public int getStartOffset() { return start.getOffset(); }
            public int getEndOffset() { return end.getOffset(); }
            public int getLayer() { return layer; }
            public TextAttributes getTextAttributes() { return attributes; }
            public HighlighterTargetArea getTargetArea() { return target; }
            public boolean isValid() { return valid; }
            public void dispose() {
                synchronized (Model.this) {
                    valid = false;
                    ranges.remove(this);
                }
            }
        }
    }
}
