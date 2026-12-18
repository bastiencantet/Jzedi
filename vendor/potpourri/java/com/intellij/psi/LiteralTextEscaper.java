package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import java.util.Objects;

public abstract class LiteralTextEscaper<T extends PsiLanguageInjectionHost> {
    protected final T myHost;

    protected LiteralTextEscaper(T host) { myHost = Objects.requireNonNull(host); }

    public abstract boolean decode(TextRange rangeInsideHost, StringBuilder output);
    public abstract int getOffsetInHost(int decodedOffset, TextRange rangeInsideHost);
    public TextRange getRelevantTextRange() { return TextRange.from(0, myHost.getTextLength()); }
    public abstract boolean isOneLine();

    public static <T extends PsiLanguageInjectionHost> LiteralTextEscaper<T> createSimple(T host) {
        return createSimple(host, true);
    }

    public static <T extends PsiLanguageInjectionHost> LiteralTextEscaper<T> createSimple(T host, boolean oneLine) {
        return new LiteralTextEscaper<>(host) {
            @Override public boolean decode(TextRange range, StringBuilder output) {
                if (!getRelevantTextRange().contains(range)) return false;
                output.append(myHost.getText(), range.getStartOffset(), range.getEndOffset());
                return true;
            }
            @Override public int getOffsetInHost(int offset, TextRange range) {
                return offset < 0 || offset > range.getLength() ? -1 : range.getStartOffset() + offset;
            }
            @Override public boolean isOneLine() { return oneLine; }
        };
    }
}
