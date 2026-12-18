package com.intellij.util.io;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Pattern;

/** Syntax helpers for URL strings. They neither resolve paths nor open connections. */
public final class URLUtil {
    public static final String SCHEME_SEPARATOR = "://";
    // Callers use the MIME type, charset, encoding and payload as separate groups.
    public static final Pattern DATA_URI_PATTERN =
        Pattern.compile("data:([^,;]+/[^,;]+)(;charset[=:][^,;]+)?(;base64)?,(.+)");

    private URLUtil() {}

    public static String urlToPath(String url) {
        if (url == null) return "";
        int separator = url.indexOf(SCHEME_SEPARATOR);
        return separator < 0 ? url : url.substring(separator + SCHEME_SEPARATOR.length());
    }

    public static boolean containsScheme(String value) {
        return value.contains(SCHEME_SEPARATOR);
    }

    public static String unescapePercentSequences(String value) {
        return unescapePercentSequences(value, 0, value.length()).toString();
    }

    public static CharSequence unescapePercentSequences(CharSequence value, int start, int end) {
        Objects.checkFromToIndex(start, end, value.length());
        StringBuilder result = null;
        int verbatim = start;
        int at = start;
        // A plus sign is a literal path character. Only contiguous percent octets
        // form a UTF-8 sequence. Leave malformed and incomplete escapes in place.
        while (at < end) {
            if (octet(value, at, end) < 0) {
                at++;
                continue;
            }
            if (result == null) result = new StringBuilder(end - start);
            result.append(value, verbatim, at);
            int run = at;
            while (octet(value, at, end) >= 0) at += 3;
            byte[] data = new byte[(at - run) / 3];
            for (int i = 0; i < data.length; i++) data[i] = (byte) octet(value, run + 3 * i, end);
            result.append(new String(data, StandardCharsets.UTF_8));
            verbatim = at;
        }
        return result == null ? value.subSequence(start, end) : result.append(value, verbatim, end);
    }

    private static int octet(CharSequence value, int index, int end) {
        if (end - index < 3 || value.charAt(index) != '%') return -1;
        char first = value.charAt(index + 1);
        char second = value.charAt(index + 2);
        if (first > 127 || second > 127) return -1;
        int high = Character.digit(first, 16);
        int low = Character.digit(second, 16);
        return high < 0 || low < 0 ? -1 : (high << 4) | low;
    }
}
