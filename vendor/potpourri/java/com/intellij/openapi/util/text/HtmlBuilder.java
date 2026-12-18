package com.intellij.openapi.util.text;

import java.util.ArrayList;
import java.util.List;

public final class HtmlBuilder {
    private final List<HtmlChunk> chunks = new ArrayList<>();

    public HtmlBuilder append(HtmlChunk chunk) {
        if (!java.util.Objects.requireNonNull(chunk).isEmpty()) chunks.add(chunk);
        return this;
    }
    public HtmlBuilder append(HtmlBuilder builder) {
        if (builder == this) throw new IllegalArgumentException("Cannot add builder to itself");
        chunks.addAll(builder.chunks);
        return this;
    }
    public HtmlBuilder append(String value) { return append(HtmlChunk.text(value)); }
    public HtmlBuilder appendRaw(String value) { return append(HtmlChunk.raw(value)); }
    public HtmlBuilder appendLink(String url, String label) { return append(HtmlChunk.link(url, label)); }
    public HtmlBuilder appendWithSeparators(HtmlChunk separator, Iterable<? extends HtmlChunk> values) {
        boolean first = true;
        for (var value : values) {
            if (!first) append(separator);
            append(value);
            first = false;
        }
        return this;
    }
    public HtmlBuilder nbsp() { return nbsp(1); }
    public HtmlBuilder nbsp(int count) { return append(HtmlChunk.nbsp(count)); }
    public HtmlBuilder br() { return append(HtmlChunk.br()); }
    public HtmlBuilder hr() { return append(HtmlChunk.hr()); }
    public HtmlChunk.Element wrapWith(String tag) { return toFragment().wrapWith(tag); }
    public HtmlChunk.Element wrapWith(HtmlChunk.Element element) { return toFragment().wrapWith(element); }
    public HtmlChunk.Element wrapWithHtmlBody() { return wrapWith(HtmlChunk.body()).wrapWith(HtmlChunk.html()); }
    public boolean isEmpty() { return chunks.isEmpty(); }
    public HtmlChunk toFragment() { return chunks.stream().collect(HtmlChunk.toFragment()); }
    @Override public String toString() { return toFragment().toString(); }
    public void clear() { chunks.clear(); }
    public void clearAndAppend(HtmlChunk value) { clear(); append(value); }
}
