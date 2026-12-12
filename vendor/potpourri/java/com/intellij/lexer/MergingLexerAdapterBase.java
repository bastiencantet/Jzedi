package com.intellij.lexer;

import com.intellij.psi.tree.IElementType;

public abstract class MergingLexerAdapterBase extends DelegateLexer {
    private IElementType type;
    private int start;
    private int state;

    public MergingLexerAdapterBase(Lexer delegate) {
        super(delegate);
    }

    public abstract MergeFunction getMergeFunction();
    public Lexer getOriginal() { return getDelegate(); }

    @Override public void start(CharSequence buffer, int startOffset, int endOffset, int initialState) {
        super.start(buffer, startOffset, endOffset, initialState);
        clearToken();
    }

    private void clearToken() {
        type = null;
        start = state = 0;
    }

    // The delegate stays on the first token *after* the merged range.
    private void locate() {
        if (type != null) return;
        type = myDelegate.getTokenType();
        start = myDelegate.getTokenStart();
        state = myDelegate.getState();
        if (type != null) {
            myDelegate.advance();
            type = getMergeFunction().merge(type, myDelegate);
        }
    }

    @Override public IElementType getTokenType() { locate(); return type; }
    @Override public int getState() { locate(); return state; }
    @Override public int getTokenStart() { locate(); return start; }
    @Override public int getTokenEnd() { locate(); return myDelegate.getTokenStart(); }
    @Override public void advance() { clearToken(); }

    private record Position(int getOffset, IElementType type, int state, LexerPosition next)
            implements LexerPosition {
        @Override public int getState() { return next.getState(); }
    }

    @Override public LexerPosition getCurrentPosition() {
        return new Position(start, type, state, myDelegate.getCurrentPosition());
    }

    @Override public void restore(LexerPosition position) {
        Position saved = (Position)position;
        myDelegate.restore(saved.next());
        start = saved.getOffset();
        state = saved.state();
        type = saved.type();
    }

    @Override public String toString() { return getClass().getName() + "[" + myDelegate + "]"; }
}
