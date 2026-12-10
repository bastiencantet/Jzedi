package com.intellij.ide;

import java.text.MessageFormat;
import java.util.Map;
import java.util.function.Supplier;

public final class IdeBundle {
    private static final Map<String, String> LABELS = Map.of(
        "button.delete", "Delete",
        "button.cancel", "Cancel",
        "button.remove", "Remove"
    );
    private IdeBundle() {}

    public static String message(String key, Object... arguments) {
        String pattern = LABELS.get(key);
        if (pattern == null) return key;
        return arguments.length == 0 ? pattern : MessageFormat.format(pattern, arguments);
    }

    public static Supplier<String> messagePointer(String key, Object... arguments) {
        return () -> message(key, arguments);
    }
}
