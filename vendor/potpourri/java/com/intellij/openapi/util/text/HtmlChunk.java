package com.intellij.openapi.util.text;

import java.util.Objects;

public final class HtmlChunk {
    private final String text;

    private HtmlChunk(String text) { this.text = text; }

    public static HtmlChunk text(String value) {
        return new HtmlChunk(Objects.requireNonNull(value));
    }

    public String getPlainText() { return text; }

    @Override public String toString() { return StringUtil.escapeXmlEntities(text); }
}
