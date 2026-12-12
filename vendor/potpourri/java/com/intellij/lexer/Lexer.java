package com.intellij.lexer;

import com.intellij.psi.tree.IElementType;

public abstract class Lexer {
    public abstract void start(CharSequence buffer, int startOffset, int endOffset, int initialState);

    public final void start(CharSequence buffer, int startOffset, int endOffset) {
        start(buffer, startOffset, endOffset, 0);
    }

    public final void start(CharSequence buffer) {
        start(buffer, 0, buffer.length(), 0);
    }

    public CharSequence getTokenSequence() {
        return getBufferSequence().subSequence(getTokenStart(), getTokenEnd());
    }

    public String getTokenText() {
        return getTokenSequence().toString();
    }

    public abstract int getState();
    public abstract IElementType getTokenType();
    public abstract int getTokenStart();
    public abstract int getTokenEnd();
    public abstract void advance();
    public abstract LexerPosition getCurrentPosition();
    public abstract void restore(LexerPosition position);
    public abstract CharSequence getBufferSequence();
    public abstract int getBufferEnd();
}
