package com.intellij.openapi.util.io;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class FileUtil {
    private FileUtil() {}

    public static CharSequence getExtension(CharSequence fileName) {
        for (int index = fileName.length() - 1; index >= 0; index--) {
            if (fileName.charAt(index) == '.') return fileName.subSequence(index + 1, fileName.length());
        }
        return "";
    }

    public static String toCanonicalPath(String path) {
        if (path == null || path.isEmpty()) return path;
        String systemIndependent = path.replace('\\', '/');
        try { return Path.of(systemIndependent).normalize().toString().replace('\\', '/'); }
        catch (InvalidPathException invalid) { return systemIndependent; }
    }
}
