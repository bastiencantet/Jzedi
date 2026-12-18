package com.intellij.openapi.editor.ex.util;

import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import java.util.Objects;

public class LayerDescriptor {
    private final SyntaxHighlighter highlighter;
    private final String tokenSeparator;
    private final TextAttributesKey background;

    public LayerDescriptor(SyntaxHighlighter highlighter, String tokenSeparator, TextAttributesKey background) {
        this.highlighter = Objects.requireNonNull(highlighter);
        this.tokenSeparator = Objects.requireNonNull(tokenSeparator);
        this.background = background;
    }

    public LayerDescriptor(SyntaxHighlighter highlighter, String tokenSeparator) {
        this(highlighter, tokenSeparator, null);
    }

    SyntaxHighlighter getLayerHighlighter() { return highlighter; }
    String getTokenSeparator() { return tokenSeparator; }
    TextAttributesKey getBackgroundKey() { return background; }
}
