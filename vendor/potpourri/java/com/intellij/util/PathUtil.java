package com.intellij.util;

import com.intellij.openapi.util.SystemInfo;

public final class PathUtil {
    private PathUtil() {}

    public static String toSystemIndependentName(String path) {
        return path == null ? null : path.replace('\\', '/');
    }

    public static String toSystemDependentName(String path) {
        char separator = java.io.File.separatorChar;
        return path == null ? null : path.replace('/', separator).replace('\\', separator);
    }

    public static String getFileName(String path) {
        if (path == null || path.isEmpty()) return "";
        int end = endOfName(path);
        int separator = beforeName(path, end);
        if (isWindowsShareRoot(path, separator)) return path.substring(0, end);
        return path.substring(separator + 1, end);
    }

    public static String getFileExtension(String path) {
        if (path == null || path.isEmpty()) return null;
        int end = endOfName(path);
        int dot = path.lastIndexOf('.', end - 1);
        return dot > beforeName(path, end) ? path.substring(dot + 1, end) : null;
    }

    private static int endOfName(String path) {
        int end = path.length();
        while (end > 0 && isSeparator(path.charAt(end - 1))) end--;
        return end;
    }

    private static int beforeName(String path, int end) {
        return Math.max(path.lastIndexOf('/', end - 1), path.lastIndexOf('\\', end - 1));
    }

    private static boolean isWindowsShareRoot(String path, int separator) {
        return SystemInfo.isWindows && separator >= 1 && path.charAt(0) == path.charAt(1)
                && isSeparator(path.charAt(0))
                && (separator == 1 || (!isSeparator(path.charAt(2)) && path.charAt(2) != '.'
                        && beforeName(path, separator) == 1));
    }

    private static boolean isSeparator(char character) {
        return character == '/' || character == '\\';
    }
}
