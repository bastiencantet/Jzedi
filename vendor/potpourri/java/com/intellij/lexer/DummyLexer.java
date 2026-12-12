package com.intellij.lexer;

import com.intellij.psi.tree.IElementType;
import java.util.Objects;

/** Covers the selected buffer segment with a single token. */
public class DummyLexer extends LexerBase {
    private final IElementType tokenType;
    private CharSequence buffer = "";
    private int startOffset;
    private int endOffset;

    public DummyLexer(IElementType tokenType) {
        this.tokenType = Objects.requireNonNull(tokenType);
    }

    @Override public void start(CharSequence value, int start, int end, int initialState) {
        Objects.checkFromToIndex(start, end, value.length());
        buffer = value;
        startOffset = start;
        endOffset = end;
    }

    @Override public CharSequence getBufferSequence() { return buffer; }
    @Override public int getBufferEnd() { return endOffset; }
    @Override public int getState() { return 0; }
    @Override public IElementType getTokenType() { return startOffset < endOffset ? tokenType : null; }
    @Override public int getTokenStart() { return startOffset; }
    @Override public int getTokenEnd() { return endOffset; }
    @Override public void advance() { startOffset = endOffset; }
}
