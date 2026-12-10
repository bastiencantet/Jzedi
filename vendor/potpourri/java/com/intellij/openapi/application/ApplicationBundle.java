package com.intellij.openapi.application;

import java.text.MessageFormat;
import java.util.Map;

public final class ApplicationBundle {
    private static final Map<String, String> LABELS = Map.of(
            "checkbox.font.bold", "Bold",
            "checkbox.font.italic", "Italic"
    );

    private ApplicationBundle() {}

    public static String message(String key, Object... arguments) {
        String pattern = LABELS.get(key);
        if (pattern == null) return key;
        return arguments.length == 0 ? pattern : MessageFormat.format(pattern, arguments);
    }
}
