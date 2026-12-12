package com.intellij.lexer;

import com.intellij.psi.tree.IElementType;
import java.io.IOException;

public interface FlexLexer {
    void yybegin(int state);
    int yystate();
    int getTokenStart();
    int getTokenEnd();
    IElementType advance() throws IOException;
    void reset(CharSequence buffer, int start, int end, int initialState);
}
