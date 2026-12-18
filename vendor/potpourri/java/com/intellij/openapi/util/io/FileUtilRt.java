package com.intellij.openapi.util.io;

import com.intellij.openapi.util.SystemInfo;

import java.io.File;

public final class FileUtilRt {
    private FileUtilRt() {}

    public static String toSystemDependentName(String path, char separator) {
        return path.replace('/', separator).replace('\\', separator);
    }

    public static CharSequence getExtension(CharSequence name, String defaultValue) {
        for (int i = name.length() - 1; i >= 0; i--) {
            if (name.charAt(i) == '.') return name.subSequence(i + 1, name.length());
        }
        return defaultValue;
    }

    public static String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1);
    }

    public static boolean pathsEqual(String left, String right) {
        if (left == right) return true;
        if (left == null || right == null) return false;
        String leftPath = toCanonicalPath(left, File.separatorChar, true);
        String rightPath = toCanonicalPath(right, File.separatorChar, true);
        return SystemInfo.isFileSystemCaseSensitive ? leftPath.equals(rightPath) : leftPath.equalsIgnoreCase(rightPath);
    }

    // BEGIN GENERATED API ADAPTERS
    public static CharSequence getExtension(CharSequence name) {
        return getExtension(name, "");
    }

    public static String toSystemDependentName(String path) {
        return toSystemDependentName(path, File.separatorChar);
    }
    // END GENERATED API ADAPTERS

    public static String toSystemIndependentName(String path) {
        return path.replace('\\', '/');
    }

    public static String toCanonicalPath(String path, char separator, boolean removeTrailingSlash) {
        if (path == null || path.isEmpty()) return path;
        String input = path.replace(separator, '/');
        boolean drive = input.length() >= 3 && input.charAt(1) == ':' && input.charAt(2) == '/'
                && Character.isLetter(input.charAt(0));
        String prefix = drive ? input.substring(0, 2) : "";
        String normalized;
        try {
            normalized = prefix + java.nio.file.Path.of(input.substring(prefix.length())).normalize();
        } catch (java.nio.file.InvalidPathException invalid) {
            return input;
        }
        if (java.io.File.separatorChar != '/')
            normalized = normalized.replace(java.io.File.separatorChar, '/');
        if (!removeTrailingSlash && input.endsWith("/") && !normalized.isEmpty() && !normalized.endsWith("/"))
            return normalized + "/";
        return normalized;
    }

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
