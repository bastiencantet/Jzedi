package com.intellij.util.io;

import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;

public final class Sanitize_nameKt {
    private static final String INVALID = "/\\:*?\"<>|";
    private Sanitize_nameKt() {}

    public static String sanitizeFileName(String name, String replacement, boolean truncate,
                                          Predicate<Character> forbidden) {
        var safe = new StringBuilder();
        for (int offset = 0; offset < name.length(); offset++) {
            char current = name.charAt(offset);
            if (INVALID.indexOf(current) >= 0 || Character.isISOControl(current)
                    || forbidden != null && forbidden.test(current)) {
                if (replacement != null) safe.append(replacement);
            } else {
                safe.append(current);
            }
        }
        String result = safe.toString();
        if (result.isEmpty() || result.equals(".") || result.equals("..")) return "_";
        if (!truncate || result.getBytes(StandardCharsets.UTF_8).length <= 255) return result;
        int offset = 0;
        int bytes = 0;
        while (offset < result.length()) {
            int point = result.codePointAt(offset);
            int length = point <= 0x7f ? 1 : point <= 0x7ff ? 2 : point <= 0xffff ? 3 : 4;
            if (bytes + length > 255) break;
            bytes += length;
            offset += Character.charCount(point);
        }
        return result.substring(0, offset);
    }

    public static String sanitizeFileName$default(String name, String replacement, boolean truncate,
                                                  Predicate<Character> forbidden, int mask, Object marker) {
        return sanitizeFileName(name, (mask & 2) != 0 ? "_" : replacement,
                (mask & 4) != 0 || truncate, (mask & 8) != 0 ? null : forbidden);
    }
}
