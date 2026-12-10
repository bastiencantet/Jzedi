package com.intellij.openapi.util.io;

public final class FileUtilRt {
    private FileUtilRt() {}

    public static CharSequence getNameWithoutExtension(CharSequence name) {
        for (int i = name.length() - 1; i >= 0; i--) {
            if (name.charAt(i) == '.') return name.subSequence(0, i);
        }
        return name;
    }
}
