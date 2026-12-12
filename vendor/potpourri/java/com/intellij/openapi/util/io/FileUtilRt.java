package com.intellij.openapi.util.io;

public final class FileUtilRt {
    private FileUtilRt() {}

    public static String getNameWithoutExtension(String name) {
        return getNameWithoutExtension((CharSequence)name).toString();
    }

    public static boolean extensionEquals(String name, String extension) {
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        int dot = name.lastIndexOf('.');
        if (dot <= slash) return extension.isEmpty();
        return name.length() - dot - 1 == extension.length() &&
                name.regionMatches(dot + 1, extension, 0, extension.length());
    }

    public static CharSequence getNameWithoutExtension(CharSequence name) {
        for (int i = name.length() - 1; i >= 0; i--) {
            char character = name.charAt(i);
            if (character == '.') return name.subSequence(0, i);
            if (character == '/' || character == '\\') break;
        }
        return name;
    }
}
