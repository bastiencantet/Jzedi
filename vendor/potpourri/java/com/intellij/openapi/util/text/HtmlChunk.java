package com.intellij.openapi.util.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collector;
import java.util.stream.Collectors;
import javax.swing.Icon;

/** Immutable fragments. Raw markup is accepted only through the explicit raw APIs. */
public abstract class HtmlChunk {
    private static final HtmlChunk EMPTY = new Text("", false);

    public abstract void appendTo(StringBuilder out);
    public boolean isEmpty() { return false; }
    public Icon findIcon(String id) { return null; }
    public HtmlChunk applyStyles(Map<String, String> styles) { return this; }

    /** Plain text for hosted tooltips, with text nodes kept separate from markup. */
    public String getPlainText() { return toString(); }

    @Override public String toString() {
        var out = new StringBuilder();
        appendTo(out);
        return out.toString();
    }

    public Element wrapWith(String tag) { return wrapWith(tag(tag)); }
    public Element wrapWith(Element element) { return element.child(this); }
    public Element code() { return wrapWith("code"); }
    public Element bold() { return wrapWith("b"); }
    public Element italic() { return wrapWith("i"); }
    public Element strikethrough() { return wrapWith("s"); }

    public static Element tag(String name) { return new Element(name, Map.of(), List.of(), null); }
    public static Element div() { return tag("div"); }
    public static Element div(String style) { return div().style(style); }
    public static Element span() { return tag("span"); }
    public static Element span(String style) { return span().style(style); }
    public static Element br() { return tag("br"); }
    public static Element li() { return tag("li"); }
    public static Element ul() { return tag("ul"); }
    public static Element hr() { return tag("hr"); }
    public static Element p() { return tag("p"); }
    public static Element head() { return tag("head"); }
    public static Element styleTag(String css) { return tag("style").addRaw(css); }
    public static Element font(String color) { return tag("font").attr("color", color); }
    public static Element font(int size) { return tag("font").attr("size", size); }
    public static Element body() { return tag("body"); }
    public static Element html() { return tag("html"); }
    public static Element icon(String id, Icon icon) {
        return new Element("icon", Map.of("src", id), List.of(), Objects.requireNonNull(icon));
    }
    public static Element link(String url, String label) { return link(url, text(label)); }
    public static Element link(String url, HtmlChunk label) { return tag("a").attr("href", url).child(label); }

    public static HtmlChunk empty() { return EMPTY; }
    public static HtmlChunk text(String value) { return value.isEmpty() ? empty() : new Text(value, false); }
    public static HtmlChunk raw(String value) { return value.isEmpty() ? empty() : new Text(value, true); }
    public static HtmlChunk htmlEntity(String entity) {
        if (!entity.startsWith("&") || !entity.endsWith(";")) throw new IllegalArgumentException("Invalid entity");
        return raw(entity);
    }
    public static HtmlChunk nbsp() { return nbsp(1); }
    public static HtmlChunk nbsp(int count) {
        if (count < 1) throw new IllegalArgumentException("Expected a positive number of spaces");
        return new Spaces(count);
    }

    @SafeVarargs public static HtmlChunk template(String template, Map.Entry<String, HtmlChunk>... bindings) {
        var slots = template.split("\\$", -1);
        if (slots.length % 2 == 0) throw new IllegalArgumentException("Unpaired template delimiter");
        var values = new HashMap<String, HtmlChunk>();
        for (var entry : bindings) {
            if (values.putIfAbsent(entry.getKey(), Objects.requireNonNull(entry.getValue())) != null)
                throw new IllegalStateException("Duplicate template key: " + entry.getKey());
        }
        var result = new HtmlBuilder();
        for (int i = 0; i < slots.length; i++) {
            if (i % 2 == 0) result.append(slots[i]);
            else if (slots[i].isEmpty()) result.append("$");
            else result.append(Objects.requireNonNull(values.get(slots[i]), slots[i]));
        }
        return result.toFragment();
    }

    public static HtmlChunk template(String template, String key, HtmlChunk value) {
        return template(template, Map.entry(key, value));
    }

    public static HtmlChunk fragment(HtmlChunk... chunks) {
        return Arrays.stream(chunks).collect(toFragment());
    }
    public static Collector<HtmlChunk, ?, HtmlChunk> toFragment() { return toFragment(empty()); }
    public static Collector<HtmlChunk, ?, HtmlChunk> toFragment(HtmlChunk separator) {
        return Collectors.collectingAndThen(Collectors.<HtmlChunk>toList(), elements -> {
            var result = new ArrayList<HtmlChunk>();
            for (var chunk : elements) {
                if (!result.isEmpty() && !separator.isEmpty()) result.add(separator);
                if (!chunk.isEmpty()) result.add(chunk);
            }
            return switch (result.size()) {
                case 0 -> empty();
                case 1 -> result.get(0);
                default -> new Fragment(List.copyOf(result));
            };
        });
    }

    private static final class Text extends HtmlChunk {
        private final String content;
        private final boolean raw;
        Text(String content, boolean raw) { this.content = content; this.raw = raw; }
        @Override public boolean isEmpty() { return content.isEmpty(); }
        @Override public void appendTo(StringBuilder out) {
            out.append(raw ? content : StringUtil.escapeXmlEntities(content).replace("\n", "<br/>"));
        }
        @Override public String getPlainText() { return content; }
        @Override public boolean equals(Object other) {
            return other instanceof Text text && text.raw == raw && text.content.equals(content);
        }
        @Override public int hashCode() { return Objects.hash(content, raw); }
    }

    private static final class Spaces extends HtmlChunk {
        private final int count;
        Spaces(int count) { this.count = count; }
        @Override public void appendTo(StringBuilder out) { out.append("&nbsp;".repeat(count)); }
        @Override public String getPlainText() { return " ".repeat(count); }
        @Override public boolean equals(Object other) { return other instanceof Spaces spaces && spaces.count == count; }
        @Override public int hashCode() { return count; }
    }

    private static Icon find(List<HtmlChunk> children, String id) {
        for (var child : children) {
            var icon = child.findIcon(id);
            if (icon != null) return icon;
        }
        return null;
    }

    private static String plain(List<HtmlChunk> children) {
        var out = new StringBuilder();
        children.forEach(child -> out.append(child.getPlainText()));
        return out.toString();
    }

    private static final class Fragment extends HtmlChunk {
        private final List<HtmlChunk> chunks;
        Fragment(List<HtmlChunk> chunks) { this.chunks = chunks; }
        @Override public void appendTo(StringBuilder out) { chunks.forEach(chunk -> chunk.appendTo(out)); }
        @Override public Icon findIcon(String id) { return find(chunks, id); }
        @Override public String getPlainText() { return plain(chunks); }
        @Override public HtmlChunk applyStyles(Map<String, String> styles) {
            return chunks.stream().map(chunk -> chunk.applyStyles(styles)).collect(toFragment());
        }
        @Override public boolean equals(Object other) {
            return other instanceof Fragment fragment && fragment.chunks.equals(chunks);
        }
        @Override public int hashCode() { return chunks.hashCode(); }
    }

    public static class Element extends HtmlChunk {
        private final String tag;
        private final Map<String, String> attributes;
        private final List<HtmlChunk> children;
        private final Icon icon;

        private Element(String tag, Map<String, String> attributes, List<HtmlChunk> children, Icon icon) {
            this.tag = Objects.requireNonNull(tag);
            this.attributes = attributes;
            this.children = children;
            this.icon = icon;
        }

        public Element attr(String name, String value) {
            var updated = new TreeMap<>(attributes);
            updated.put(name, value);
            return new Element(tag, Collections.unmodifiableMap(updated), children, icon);
        }
        public Element attr(String name, int value) { return attr(name, Integer.toString(value)); }
        public Element attr(String name) { return attr(name, null); }
        public Element style(String style) { return attr("style", style); }
        public Element setClass(String name) { return attr("class", name); }
        public Element addText(String value) { return child(text(value)); }
        public Element addRaw(String value) { return child(raw(value)); }
        public Element child(HtmlChunk value) { return children(List.of(value)); }
        public Element children(HtmlChunk... values) { return children(Arrays.asList(values)); }
        public Element children(List<? extends HtmlChunk> values) {
            if (values.isEmpty()) return this;
            var updated = new ArrayList<>(children);
            updated.addAll(values);
            return new Element(tag, attributes, List.copyOf(updated), icon);
        }
        @Override public Icon findIcon(String id) {
            return icon != null && id.equals(attributes.get("src")) ? icon : find(children, id);
        }
        @Override public String getPlainText() { return tag.equals("br") ? "\n" : plain(children); }

        @Override public HtmlChunk applyStyles(Map<String, String> styles) {
            var updated = attributes;
            var name = attributes.get("class");
            if (name != null && styles.containsKey(name)) {
                var copy = new TreeMap<>(attributes);
                copy.remove("class");
                var existing = copy.get("style");
                var prefix = existing == null ? "" : existing + (existing.endsWith(";") ? " " : "; ");
                copy.put("style", prefix + styles.get(name));
                updated = Collections.unmodifiableMap(copy);
            }
            return new Element(tag, updated, children.stream().map(child -> child.applyStyles(styles)).toList(), icon);
        }

        @Override public void appendTo(StringBuilder out) {
            out.append('<').append(tag);
            attributes.forEach((key, value) -> {
                out.append(' ').append(key);
                if (value != null) out.append("=\"").append(StringUtil.escapeXmlEntities(value)).append('"');
            });
            if (children.isEmpty()) {
                out.append("/>");
                return;
            }
            out.append('>');
            children.forEach(child -> child.appendTo(out));
            out.append("</").append(tag).append('>');
        }

        @Override public boolean equals(Object other) {
            return other instanceof Element element && tag.equals(element.tag) && attributes.equals(element.attributes)
                    && children.equals(element.children) && Objects.equals(icon, element.icon);
        }
        @Override public int hashCode() { return Objects.hash(tag, attributes, children, icon); }
    }
}
