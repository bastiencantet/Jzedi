package com.intellij.lang;

import com.intellij.psi.tree.TokenSet;
import java.util.Objects;

public final class WhitespacesBinders {
    public static final WhitespacesAndCommentsBinder DEFAULT_LEFT_BINDER = (tokens, edge, text) -> tokens.size();
    public static final WhitespacesAndCommentsBinder DEFAULT_RIGHT_BINDER = (tokens, edge, text) -> 0;
    public static final WhitespacesAndCommentsBinder GREEDY_LEFT_BINDER = DEFAULT_RIGHT_BINDER;
    public static final WhitespacesAndCommentsBinder GREEDY_RIGHT_BINDER = DEFAULT_LEFT_BINDER;

    private WhitespacesBinders() {}

    public static WhitespacesAndCommentsBinder leadingCommentsBinder(TokenSet comments) {
        Objects.requireNonNull(comments);
        return (tokens, edge, text) -> {
            for (int i = 0; i < tokens.size(); i++) {
                if (comments.contains(tokens.get(i))) return i;
            }
            return tokens.size();
        };
    }

    public static WhitespacesAndCommentsBinder trailingCommentsBinder(TokenSet comments) {
        Objects.requireNonNull(comments);
        return (tokens, edge, text) -> {
            for (int i = tokens.size(); i > 0; i--) {
                if (comments.contains(tokens.get(i - 1))) return i;
            }
            return 0;
        };
    }
}
