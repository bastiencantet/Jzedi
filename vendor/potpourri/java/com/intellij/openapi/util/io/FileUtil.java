package com.intellij.openapi.util.io;

import com.intellij.openapi.util.SystemInfo;
import com.intellij.util.SystemProperties;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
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

    public static String getLocationRelativeToUserHome(String location) {
        if (location == null || SystemInfo.isWindows || !isAbsolute(location)) return location;
        String home = SystemProperties.getUserHome();
        if (home == null || !isAbsolute(home)) return location;

        String parent = toCanonicalPath(home, File.separatorChar);
        String child = toCanonicalPath(location, File.separatorChar);
        String prefix = parent.endsWith("/") ? parent : parent + "/";
        if (child.length() <= prefix.length()
                || !child.regionMatches(!SystemInfo.isFileSystemCaseSensitive, 0, prefix, 0, prefix.length())) {
            return location;
        }
        return "~/" + child.substring(prefix.length());
    }

    public static String toSystemIndependentName(String path) { return FileUtilRt.toSystemIndependentName(path); }

    public static String toCanonicalPath(String path, char separator) {
        return FileUtilRt.toCanonicalPath(path, separator, true);
    }

    public static String toCanonicalPath(String path, boolean resolveSymlinks) {
        if (!resolveSymlinks || path == null || !path.contains("..")) return toCanonicalPath(path);
        try {
            var input = Path.of(toSystemIndependentName(path));
            var prefix = input.isAbsolute() ? input.getRoot() : Path.of("");
            for (var part : input) {
                if (part.toString().equals("..") && Files.isSymbolicLink(prefix)) {
                    // Dropping a link and ".." lexically would choose the wrong parent.
                    return toSystemIndependentName(input.toFile().getCanonicalPath());
                }
                prefix = prefix.resolve(part).normalize();
            }
        } catch (IOException | InvalidPathException | SecurityException unavailable) {
            // Fall back to the same lexical normalization as the single argument overload.
        }
        return toCanonicalPath(path);
    }

    public static String toCanonicalPath(String path) {
        if (path == null || path.isEmpty()) return path;
        String systemIndependent = path.replace('\\', '/');
        try { return Path.of(systemIndependent).normalize().toString().replace('\\', '/'); }
        catch (InvalidPathException invalid) { return systemIndependent; }
    }
}
