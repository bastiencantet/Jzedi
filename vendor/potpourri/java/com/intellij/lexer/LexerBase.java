package com.intellij.lexer;

public abstract class LexerBase extends Lexer {
    @Override public LexerPosition getCurrentPosition() {
        return new LexerPositionImpl(getTokenStart(), getState());
    }

    @Override public void restore(LexerPosition position) {
        start(getBufferSequence(), position.getOffset(), getBufferEnd(), position.getState());
    }
}
