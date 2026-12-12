package com.intellij.lexer;

import com.intellij.psi.tree.TokenSet;

public class MergingLexerAdapter extends MergingLexerAdapterBase {
    private final MergeFunction mergeFunction;

    public MergingLexerAdapter(Lexer delegate, TokenSet tokens) {
        super(delegate);
        mergeFunction = (first, remaining) -> {
            if (tokens.contains(first)) {
                while (remaining.getTokenType() == first) remaining.advance();
            }
            return first;
        };
    }

    @Override public MergeFunction getMergeFunction() { return mergeFunction; }
}
