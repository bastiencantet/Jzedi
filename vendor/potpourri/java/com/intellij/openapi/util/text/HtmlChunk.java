package com.intellij.openapi.util.text;

import java.util.Objects;

public final class HtmlChunk {
    private final String html;

    private HtmlChunk(String html) { this.html = html; }

    public static HtmlChunk text(String value) {
        return new HtmlChunk(StringUtil.escapeXmlEntities(Objects.requireNonNull(value)));
    }

    @Override public String toString() { return html; }
}
