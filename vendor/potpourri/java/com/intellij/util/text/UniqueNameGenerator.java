package com.intellij.util.text;

import com.intellij.openapi.util.Condition;
import java.util.Collection;

public final class UniqueNameGenerator {
    private UniqueNameGenerator() {}

    public static String generateUniqueName(String base, Condition<? super String> available) {
        return generate(base, "", "", available);
    }

    public static String generateUniqueName(String base, String prefix, String suffix, Collection<String> used) {
        return generate(base, prefix, suffix, candidate -> !used.contains(candidate));
    }

    private static String generate(String base, String prefix, String suffix, Condition<? super String> available) {
        String first = (prefix + base + suffix).trim();
        if (available.value(first)) return first;
        int split = base.length();
        while (split > 1 && base.length() - split < 9) {
            char digit = base.charAt(split - 1);
            if (digit < '0' || digit > '9') break;
            split--;
        }
        int start = split == base.length() ? 2 : Integer.parseInt(base.substring(split)) + 1;
        base = base.substring(0, split);
        for (int i = start; i > 0; i++) {
            String candidate = (prefix + base + i + suffix).trim();
            if (available.value(candidate)) return candidate;
        }
        throw new IllegalStateException("No available name for " + base);
    }
}
