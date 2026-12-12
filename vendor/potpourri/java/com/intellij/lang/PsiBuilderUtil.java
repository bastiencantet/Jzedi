package com.intellij.lang;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.tree.IElementType;
import java.util.Objects;

public final class PsiBuilderUtil {
    private PsiBuilderUtil() {}

    /** Checks whether the input consists of one balanced region, including its delimiters. */
    public static boolean hasProperBraceBalance(CharSequence text, Lexer lexer,
                                                IElementType opening, IElementType closing) {
        Objects.requireNonNull(opening);
        Objects.requireNonNull(closing);
        lexer.start(Objects.requireNonNull(text));
        if (lexer.getTokenType() != opening) return false;

        int level = 1;
        lexer.advance();
        while (true) {
            ProgressManager.checkCanceled();
            var token = lexer.getTokenType();
            if (token == null) return level == 0;
            if (level == 0) return false;
            if (token == opening) level++;
            else if (token == closing) level--;
            lexer.advance();
        }
    }
}
