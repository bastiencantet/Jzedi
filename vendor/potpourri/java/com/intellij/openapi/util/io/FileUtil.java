package com.intellij.openapi.util.io;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class FileUtil {
    private FileUtil() {}

    public static boolean isAbsolute(String path) {
        return !path.isEmpty() && new File(path).isAbsolute();
    }

    public static CharSequence getExtension(CharSequence fileName) {
        for (int index = fileName.length() - 1; index >= 0; index--) {
            if (fileName.charAt(index) == '.') return fileName.subSequence(index + 1, fileName.length());
        }
        return "";
    }

    public static boolean filesEqual(File left, File right) {
        if (left == null || right == null) return left == right;
        return left.toPath().toAbsolutePath().normalize().equals(right.toPath().toAbsolutePath().normalize());
    }

    public static String getRelativePath(File base, File file) {
        var root = base.toPath().toAbsolutePath().normalize();
        var target = file.toPath().toAbsolutePath().normalize();
        if (!java.util.Objects.equals(root.getRoot(), target.getRoot())) return null;
        return root.relativize(target).toString();
    }

    public static String toSystemIndependentName(String path) { return path.replace('\\', '/'); }

    public static String toCanonicalPath(String path) {
        if (path == null || path.isEmpty()) return path;
        String systemIndependent = path.replace('\\', '/');
        try { return Path.of(systemIndependent).normalize().toString().replace('\\', '/'); }
        catch (InvalidPathException invalid) { return systemIndependent; }
    }
}
