package com.intellij.openapi.editor.ex.util;

import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.psi.tree.IElementType;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class LayeredLexerEditorHighlighter extends LexerEditorHighlighter {
    private final Map<IElementType, LayerDescriptor> layers = new IdentityHashMap<>();
    private List<Segment> base = List.of();

    public LayeredLexerEditorHighlighter(SyntaxHighlighter highlighter, EditorColorsScheme scheme) {
        super(highlighter, scheme);
    }

    public synchronized void registerLayer(IElementType type, LayerDescriptor layer) {
        layers.put(Objects.requireNonNull(type), Objects.requireNonNull(layer));
        invalidateTokens();
    }

    protected synchronized void unregisterLayer(IElementType type) {
        if (layers.remove(type) != null) invalidateTokens();
    }

    protected boolean updateLayers() { return false; }
    protected boolean updateLayers(DocumentEvent event) { return updateLayers(); }

    @Override public synchronized void documentChanged(DocumentEvent event) {
        if (event.getDocument() == getDocument() && updateLayers(event)) invalidateTokens();
        super.documentChanged(event);
    }

    @Override public synchronized void setText(CharSequence text) {
        if (updateLayers()) invalidateTokens();
        super.setText(text);
    }

    @Override protected List<Segment> buildSegments(String text) {
        var outer = super.buildSegments(text);
        var buffers = new IdentityHashMap<LayerDescriptor, LayerBuffer>();
        for (var segment : outer) {
            var layer = layers.get(segment.type());
            if (layer != null) buffers.computeIfAbsent(layer, LayerBuffer::new).append(text, segment);
        }
        var expanded = new IdentityHashMap<Segment, List<Segment>>();
        for (var buffer : buffers.values()) buffer.map(expanded);
        var result = new ArrayList<Segment>();
        for (var segment : outer) {
            var replacement = expanded.get(segment);
            if (replacement == null) result.add(segment);
            else result.addAll(replacement);
        }
        base = List.copyOf(outer);
        return result;
    }

    public synchronized HighlighterIterator createBaseIterator(int offset) {
        createIterator(offset);
        return iterator(base, offset, getDocument());
    }

    private record Region(Segment outer, int start, int end) {}

    /** A nested lexer observes surrounding tokens of its layer and their configured separators. */
    private static final class LayerBuffer {
        private final LayerDescriptor layer;
        private final StringBuilder text = new StringBuilder();
        private final List<Region> regions = new ArrayList<>();

        LayerBuffer(LayerDescriptor layer) { this.layer = layer; }

        void append(String fileText, Segment segment) {
            if (!regions.isEmpty()) text.append(layer.getTokenSeparator());
            int start = text.length();
            text.append(fileText, segment.start(), segment.end());
            regions.add(new Region(segment, start, text.length()));
        }

        void map(Map<Segment, List<Segment>> expanded) {
            var syntax = layer.getLayerHighlighter();
            var tokens = lex(text.toString(), syntax, syntax.getHighlightingLexer(), layer.getBackgroundKey());
            int index = 0;
            for (var region : regions) {
                var replacement = new ArrayList<Segment>();
                while (index < tokens.size()) {
                    var token = tokens.get(index);
                    if (token.start() >= region.end()) break;
                    int from = Math.max(token.start(), region.start());
                    int to = Math.min(token.end(), region.end());
                    if (from < to) {
                        int documentDelta = region.outer().start() - region.start();
                        replacement.add(new Segment(from + documentDelta, to + documentDelta, token.type(),
                                token.syntax(), token.background()));
                    }
                    if (token.end() > region.end()) break;
                    index++;
                }
                expanded.put(region.outer(), replacement);
            }
        }
    }
}
