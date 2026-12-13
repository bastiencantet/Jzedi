package com.intellij.util;

import com.intellij.openapi.util.Couple;
import com.intellij.openapi.util.text.StringUtil;

public final class UriUtil {
    private UriUtil() {}

    public static String trimTrailingSlashes(String value) {
        return StringUtil.trimTrailing(value, '/');
    }

    public static String trimLeadingSlashes(String value) {
        return StringUtil.trimLeading(value, '/');
    }

    public static String trimParameters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if ("?#;".indexOf(value.charAt(i)) >= 0) return value.substring(0, i);
        }
        return value;
    }

    public static Couple<String> splitScheme(String value) {
        int split = value.indexOf("://");
        return split < 0
                ? Couple.of("", value)
                : Couple.of(value.substring(0, split), value.substring(split + 3));
    }
}
