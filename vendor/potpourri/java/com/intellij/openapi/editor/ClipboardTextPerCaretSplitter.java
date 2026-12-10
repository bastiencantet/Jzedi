package com.intellij.openapi.editor;

import java.util.*;

public final class ClipboardTextPerCaretSplitter {
    public List<String> split(String text, CaretStateTransferableData data, int count) {
        if (count < 1) throw new IllegalArgumentException("Missing paste target");
        if (count == 1) return List.of(text);
        if (data != null && data.startOffsets.length == count) {
            List<String> pieces = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int start = data.startOffsets[i], end = data.endOffsets[i];
                if (start < 0 || end < start || end > text.length())
                    throw new IllegalArgumentException("Invalid clipboard range");
                pieces.add(text.substring(start, end));
            }
            return pieces;
        }
        String[] lines = text.split("\\r\\n?|\\n", count + 1);
        if (lines.length == count || (lines.length == count + 1 && lines[count].isEmpty()))
            return Arrays.asList(lines).subList(0, count);
        return Collections.nCopies(count, text);
    }
}
