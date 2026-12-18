package com.intellij.openapi.editor.ex.util;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.editor.highlighter.HighlighterClient;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.fileTypes.PlainSyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Creates immutable token ranges from a syntax lexer and keeps them synchronized with the document. */
public class LexerEditorHighlighter implements EditorHighlighter {
    protected CharSequence myText = "";
    private final Lexer lexer;
    private final SyntaxHighlighter syntax;
    private volatile EditorColorsScheme scheme;
    private volatile HighlighterClient client;
    private List<Segment> segments = List.of();
    private volatile boolean invalidated;

    protected record Segment(int start, int end, IElementType type, SyntaxHighlighter syntax,
                             TextAttributesKey background) {
        TextAttributesKey[] keys() {
            var keys = Objects.requireNonNull(syntax.getTokenHighlights(type));
            if (background == null) return keys.clone();
            return com.intellij.openapi.fileTypes.SyntaxHighlighterBase.pack(background, keys);
        }
    }

    public LexerEditorHighlighter(SyntaxHighlighter highlighter, EditorColorsScheme scheme) {
        this.syntax = Objects.requireNonNull(highlighter);
        this.lexer = Objects.requireNonNull(highlighter.getHighlightingLexer());
        this.scheme = Objects.requireNonNull(scheme);
    }

    public boolean isPlain() { return syntax instanceof PlainSyntaxHighlighter; }
    public boolean isValid() { return !invalidated; }
    public int getPriority() { return 80; }
    public EditorColorsScheme getScheme() { return scheme; }
    public SyntaxHighlighter getSyntaxHighlighter() { return syntax; }
    protected Lexer getLexer() { return lexer; }
    public HighlighterClient getClient() { return client; }
    protected final Document getDocument() {
        var current = client;
        return current == null ? null : current.getDocument();
    }

    @Override public synchronized void setEditor(HighlighterClient value) {
        if (client != null) throw new IllegalStateException("Highlighters cannot be reused with different editors");
        client = Objects.requireNonNull(value);
    }

    @Override public void setColorScheme(EditorColorsScheme value) { scheme = Objects.requireNonNull(value); }

    @Override public synchronized void setText(CharSequence text) {
        String snapshot = text.toString();
        if (!invalidated && snapshot.contentEquals(myText)) return;
        List<Segment> updated = List.copyOf(buildSegments(snapshot));
        myText = snapshot;
        segments = updated;
        invalidated = false;
    }

    protected final synchronized void invalidateTokens() { invalidated = true; }

    protected List<Segment> buildSegments(String text) { return lex(text, syntax, lexer, null); }

    protected static List<Segment> lex(String text, SyntaxHighlighter syntax, Lexer lexer, TextAttributesKey background) {
        lexer.start(text);
        var result = new ArrayList<Segment>();
        int previous = 0;
        int zeroWidthCount = 0;
        for (IElementType type; (type = lexer.getTokenType()) != null; lexer.advance()) {
            ProgressManager.checkCanceled();
            int start = lexer.getTokenStart();
            int end = lexer.getTokenEnd();
            if (start < previous || start > end || end > text.length())
                throw new IllegalStateException("Invalid highlighting token range " + start + ".." + end + " for " + type);
            if (start > previous) result.add(new Segment(previous, start, TokenType.BAD_CHARACTER, syntax, background));
            if (end > start) {
                result.add(new Segment(start, end, type, syntax, background));
                zeroWidthCount = 0;
            } else if (++zeroWidthCount > 4096) {
                throw new IllegalStateException("Highlighting lexer made no progress at " + start);
            }
            previous = end;
        }
        if (previous < text.length()) result.add(new Segment(previous, text.length(), TokenType.BAD_CHARACTER, syntax, background));
        return result;
    }

    public final synchronized boolean checkContentIsEqualTo(CharSequence text) {
        var document = getDocument();
        return document != null && !invalidated && document.getText().contentEquals(myText)
                && document.getText().contentEquals(text);
    }

    @Override public void documentChanged(DocumentEvent event) {
        var current = client;
        if (current == null || current.getDocument() != event.getDocument()) return;
        setText(event.getDocument().getImmutableCharSequence());
        current.repaint(event.getOffset(), event.getDocument().getTextLength());
    }

    @Override public synchronized HighlighterIterator createIterator(int startOffset) {
        var document = getDocument();
        if (document != null) setText(document.getImmutableCharSequence());
        else if (invalidated) setText(myText);
        return iterator(segments, startOffset, document);
    }

    protected final HighlighterIterator iterator(List<Segment> snapshot, int offset, Document document) {
        int low = 0;
        int high = snapshot.size();
        if (high > 0) {
            offset = Math.max(0, Math.min(offset, snapshot.get(high - 1).end() - 1));
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (offset >= snapshot.get(middle).end()) low = middle + 1;
                else high = middle;
            }
        }
        return new TokenIterator(snapshot, low, document);
    }

    private final class TokenIterator implements HighlighterIterator {
        private final List<Segment> snapshot;
        private final Document document;
        private int index;

        TokenIterator(List<Segment> snapshot, int index, Document document) {
            this.snapshot = snapshot;
            this.index = index;
            this.document = document;
        }

        private Segment segment() { return snapshot.get(index); }
        @Override public int getStart() { return segment().start(); }
        @Override public int getEnd() { return segment().end(); }
        @Override public IElementType getTokenType() { return segment().type(); }
        @Override public TextAttributesKey[] getTextAttributesKeys() { return segment().keys(); }
        @Override public TextAttributes getTextAttributes() {
            var result = new TextAttributes();
            var colors = scheme;
            for (var key : getTextAttributesKeys()) {
                var value = colors.getAttributes(key);
                if (value == null) continue;
                if (value.getForegroundColor() != null) result.setForegroundColor(value.getForegroundColor());
                if (value.getBackgroundColor() != null) result.setBackgroundColor(value.getBackgroundColor());
                if (value.getEffectColor() != null) {
                    result.setEffectColor(value.getEffectColor());
                    result.setEffectType(value.getEffectType());
                }
                if (value.getErrorStripeColor() != null) result.setErrorStripeColor(value.getErrorStripeColor());
                result.setFontType(result.getFontType() | value.getFontType());
            }
            return result;
        }
        @Override public void advance() { if (index < snapshot.size()) index++; }
        @Override public void retreat() { if (index >= 0) index--; }
        @Override public boolean atEnd() { return index < 0 || index >= snapshot.size(); }
        @Override public Document getDocument() { return document; }
    }
}
