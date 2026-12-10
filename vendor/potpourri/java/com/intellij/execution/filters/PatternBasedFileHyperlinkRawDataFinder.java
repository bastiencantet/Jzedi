package com.intellij.execution.filters;

import java.util.ArrayList;
import java.util.List;

public class PatternBasedFileHyperlinkRawDataFinder {
    private final PatternHyperlinkFormat[] formats;
    private final int maximumLength;

    public PatternBasedFileHyperlinkRawDataFinder(PatternHyperlinkFormat[] formats) { this(8192, formats); }

    public PatternBasedFileHyperlinkRawDataFinder(int maximumLength, PatternHyperlinkFormat[] formats) {
        this.formats = formats.clone();
        this.maximumLength = maximumLength;
    }

    public List<FileHyperlinkRawData> find(String line) {
        if (line.length() > maximumLength) return List.of();
        var result = new ArrayList<FileHyperlinkRawData>();
        for (var format : formats) {
            var matcher = format.pattern().matcher(line);
            var parts = format.parts();
            while (matcher.find()) {
                String path = null;
                int start = -1, end = -1, sourceLine = -1, column = -1;
                for (int i = 0; i < parts.length; i++) {
                    int group = i + 1;
                    String text = matcher.group(group);
                    if (text == null) continue;
                    switch (parts[i]) {
                        case HYPERLINK -> {
                            start = matcher.start(group);
                            end = matcher.end(group);
                        }
                        case PATH -> {
                            path = text;
                            if (start < 0) {
                                start = matcher.start(group);
                                end = matcher.end(group);
                            }
                        }
                        case LINE -> sourceLine = parseIndex(text, format.zeroBasedLine());
                        case COLUMN -> column = parseIndex(text, format.zeroBasedColumn());
                    }
                }
                if (path != null && end > start) result.add(new FileHyperlinkRawData(path, sourceLine, column, start, end));
            }
        }
        return result;
    }

    private static int parseIndex(String text, boolean zeroBased) {
        try {
            int value = Integer.parseInt(text);
            return value < 0 ? -1 : value - (zeroBased ? 0 : 1);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }
}
