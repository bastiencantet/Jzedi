package com.intellij.openapi.util.text;

import java.util.Locale;

public final class Strings {
    public static final CharSequence EMPTY_CHAR_SEQUENCE = "";

    private Strings() {}

    public static boolean isEmpty(String text) { return text == null || text.isEmpty(); }
    public static boolean isEmpty(CharSequence text) { return text == null || text.length() == 0; }
    public static boolean isNotEmpty(String text) { return !isEmpty(text); }

    public static boolean areSameInstance(String first, String second) { return first == second; }

    public static String notNullize(String text) { return text == null ? "" : text; }

    public static String nullize(String text) { return nullize(text, false); }

    public static String nullize(String text, String sentinel) {
        return isEmpty(text) || text.equals(sentinel) ? null : text;
    }

    public static String nullize(String text, boolean spaces) {
        return (spaces ? isEmptyOrSpaces(text) : isEmpty(text)) ? null : text;
    }

    public static String notNullize(String text, String defaultValue) {
        if (defaultValue == null) throw new IllegalArgumentException("Expected a non-null default value");
        return text == null ? defaultValue : text;
    }

    public static boolean isEmptyOrSpaces(CharSequence text) {
        if (text == null) return true;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > ' ') return false;
        }
        return true;
    }

    public static String trimStart(String text, String prefix) {
        if (text == null || prefix == null) throw new IllegalArgumentException("Expected text and prefix");
        return text.startsWith(prefix) ? text.substring(prefix.length()) : text;
    }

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
