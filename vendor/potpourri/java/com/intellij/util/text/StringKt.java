package com.intellij.util.text;

public final class StringKt {
    private StringKt() {}

    public static String nullize(String text, boolean spaces) {
        return text == null || text.isEmpty() || spaces && text.isBlank() ? null : text;
    }

    public static String nullize$default(String text, boolean spaces, int mask, Object marker) {
        return nullize(text, (mask & 1) == 0 && spaces);
    }
}
