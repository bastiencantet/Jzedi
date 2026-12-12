package com.intellij.lexer;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import java.io.IOException;
import java.util.Objects;

public class FlexAdapter extends LexerBase {
    private final FlexLexer flex;
    private CharSequence buffer;
    private int bufferEnd;
    private Position token;
    private int nextOffset;

    private record Position(IElementType type, int getOffset, int end, int getState, int nextState)
            implements LexerPosition {}

    public FlexAdapter(FlexLexer flex) {
        this.flex = Objects.requireNonNull(flex);
    }

    public FlexLexer getFlex() {
        return flex;
    }

    @Override public void start(CharSequence input, int startOffset, int endOffset, int initialState) {
        flex.reset(input, startOffset, endOffset, initialState);
        buffer = input;
        bufferEnd = endOffset;
        nextOffset = startOffset;
        token = null;
    }

    protected void locateToken() {
        if (token != null) return;
        int state = flex.yystate();
        try {
            IElementType type = flex.advance();
            int end = flex.getTokenEnd();
            token = new Position(type, nextOffset, end, state, flex.yystate());
        } catch (IOException error) {
            Logger.getInstance(FlexAdapter.class).warn(flex.getClass().getName(), error);
            token = new Position(TokenType.BAD_CHARACTER, nextOffset, bufferEnd, state, state);
        }
    }

    private Position currentToken() {
        locateToken();
        return token;
    }

    @Override public int getState() { return currentToken().getState(); }
    @Override public IElementType getTokenType() { return currentToken().type(); }
    @Override public int getTokenStart() { return currentToken().getOffset(); }
    @Override public int getTokenEnd() { return currentToken().end(); }
    @Override public CharSequence getBufferSequence() { return buffer; }
    @Override public int getBufferEnd() { return bufferEnd; }
    @Override public LexerPosition getCurrentPosition() { return currentToken(); }

    @Override public void advance() {
        Position current = currentToken();
        if (current.type() == null) return;
        nextOffset = current.end();
        token = null;
    }

    @Override public void restore(LexerPosition position) {
        Position saved = (Position)position;
        flex.reset(buffer, saved.end(), bufferEnd, saved.nextState());
        nextOffset = saved.end();
        token = saved;
    }
}
