package com.intellij.spellchecker.util;

import com.intellij.openapi.util.text.StringUtil;

public final class Strings {
    private Strings() {}

    public static boolean isUpperCase(String word) {
        for (int i = 0; i < word.length(); i++) {
            if (!Character.isUpperCase(word.charAt(i))) return false;
        }
        return true;
    }

    public static boolean isMixedCase(String word) {
        if (word.length() < 2) return false;
        String tail = word.substring(1);
        return !tail.equals(StringUtil.toLowerCase(tail)) && !isUpperCase(word);
    }
}
