package com.intellij.openapi.util.text;

import java.util.Locale;

public final class Strings {
    public static final CharSequence EMPTY_CHAR_SEQUENCE = "";

    private Strings() {}

    public static boolean isEmpty(String text) { return text == null || text.isEmpty(); }

    public static boolean isDecimalDigit(char character) { return character >= '0' && character <= '9'; }

    public static String pluralize(String word) {
        if (word.isEmpty()) return word;
        String lower = word.toLowerCase(Locale.ROOT);
        String suffix = "s";
        int keep = word.length();
        if (lower.endsWith("y") && keep > 1 && "aeiou".indexOf(lower.charAt(keep - 2)) == -1) {
            keep--;
            suffix = "ies";
        } else if (lower.endsWith("s") || lower.endsWith("x") || lower.endsWith("z")
                || lower.endsWith("ch") || lower.endsWith("sh")) {
            suffix = "es";
        }
        if (Character.isUpperCase(word.charAt(word.length() - 1))) suffix = suffix.toUpperCase(Locale.ROOT);
        return word.substring(0, keep) + suffix;
    }
}
