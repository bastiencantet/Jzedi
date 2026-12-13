package com.intellij.lang;

import com.intellij.psi.tree.IElementType;

public interface SyntaxTreeBuilder {
    interface Production extends LighterASTNode {
        int getStartIndex();
        int getEndIndex();
        String getErrorMessage();
        boolean isCollapsed();
    }

    interface Marker extends Production {
        Marker precede();
        void setCustomEdgeTokenBinders(WhitespacesAndCommentsBinder left, WhitespacesAndCommentsBinder right);
        void drop();
        void rollbackTo();
        void done(IElementType type);
        void collapse(IElementType type);
        void error(String message);
    }

    CharSequence getOriginalText();
    void advanceLexer();
    void remapCurrentToken(IElementType type);
    IElementType getTokenType();
    IElementType lookAhead(int steps);
    IElementType rawLookup(int steps);
    int rawTokenTypeStart(int steps);
    int rawTokenIndex();
    String getTokenText();
    int getCurrentOffset();
    Marker mark();
    void error(String message);
    boolean eof();
    boolean isWhitespaceOrComment(IElementType type);
}
