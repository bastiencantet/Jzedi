package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.template.Template;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public abstract class TemplateBase extends Template {
    private StringBuilder source = new StringBuilder();
    private String text;
    private List<Segment> segments;

    private record Segment(String name, int offset) {}

    public boolean isParsed() { return segments != null; }

    public void parseSegments() {
        if (isParsed()) return;
        var rendered = new StringBuilder(source.length());
        var found = new ArrayList<Segment>();
        for (int i = 0; i < source.length();) {
            char next = source.charAt(i++);
            if (next != '$' || i == source.length()) {
                rendered.append(next);
            } else if (source.charAt(i) == '$') {
                rendered.append('$');
                i++;
            } else {
                int end = source.indexOf("$", i);
                if (end < 0 || !isVariableName(source.substring(i, end))) rendered.append('$');
                else {
                    found.add(new Segment(source.substring(i, end), rendered.length()));
                    i = end + 1;
                }
            }
        }
        text = rendered.toString();
        segments = List.copyOf(found);
    }

    private static boolean isVariableName(String name) {
        return !name.isEmpty() && name.codePoints().allMatch(c -> c == '_' || Character.isLetterOrDigit(c));
    }

    @Override public String getString() { return source.toString(); }
    public void setString(String value) { source = new StringBuilder(lines(Objects.requireNonNull(value))); segments = null; }
    @Override public String getTemplateText() { parseSegments(); return text; }
    @Override public void addTextSegment(String value) { source.append(lines(value).replace("$", "$$")); segments = null; }
    @Override public void addVariableSegment(String name) {
        if (!isVariableName(name)) throw new IllegalArgumentException("Invalid template variable name: " + name);
        source.append('$').append(name).append('$');
        segments = null;
    }
    @Override public String getSegmentName(int index) { parseSegments(); return segments.get(index).name; }
    @Override public int getSegmentOffset(int index) { parseSegments(); return segments.get(index).offset; }
    @Override public int getSegmentsCount() { parseSegments(); return segments.size(); }
    public boolean isSelectionTemplate() {
        parseSegments();
        return segments.stream().anyMatch(segment -> SELECTION.equals(segment.name));
    }

    private static String lines(String text) { return text.replace("\r\n", "\n").replace('\r', '\n'); }

    public void dropParsedData() { segments = null; }
}
