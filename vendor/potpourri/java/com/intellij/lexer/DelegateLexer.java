package com.intellij.lexer;

import com.intellij.psi.tree.IElementType;
import java.util.Objects;

public class DelegateLexer extends LexerBase {
    protected final Lexer myDelegate;

    public DelegateLexer(Lexer delegate) {
        myDelegate = Objects.requireNonNull(delegate);
    }

    public final Lexer getDelegate() { return myDelegate; }
    @Override public final CharSequence getBufferSequence() { return myDelegate.getBufferSequence(); }
    @Override public int getBufferEnd() { return myDelegate.getBufferEnd(); }
    @Override public int getState() { return myDelegate.getState(); }
    @Override public IElementType getTokenType() { return myDelegate.getTokenType(); }
    @Override public int getTokenStart() { return myDelegate.getTokenStart(); }
    @Override public int getTokenEnd() { return myDelegate.getTokenEnd(); }
    @Override public void advance() { myDelegate.advance(); }

    @Override public void start(CharSequence buffer, int startOffset, int endOffset, int initialState) {
        myDelegate.start(buffer, startOffset, endOffset, initialState);
    }
}
