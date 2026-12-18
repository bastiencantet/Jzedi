package com.intellij.openapi.util.io;

import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.util.SystemProperties;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

public final class FileUtil {
    private FileUtil() {}

    public static boolean isAbsolute(String path) {
        return !path.isEmpty() && new File(path).isAbsolute();
    }

    public static CharSequence getExtension(CharSequence fileName) {
        return FileUtilRt.getExtension(fileName);
    }

    public static String getNameWithoutExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    public static boolean exists(String path) {
        return path != null && new File(path).exists();
    }

    public static boolean isAncestor(String ancestor, String file, boolean strict) {
        return startsWith(toCanonicalPath(file), toCanonicalPath(ancestor), SystemInfo.isFileSystemCaseSensitive, strict);
    }

    public static boolean isAncestor(File ancestor, File file, boolean strict) {
        return isAncestor(ancestor.getPath(), file.getPath(), strict);
    }

    public static boolean startsWith(String path, String prefix, boolean caseSensitive, boolean strict) {
        int length = prefix.length();
        if (length == 0) return true;
        if (!path.regionMatches(!caseSensitive, 0, prefix, 0, length)) return false;
        if (length == path.length()) return !strict;
        return isPathSeparator(prefix.charAt(length - 1)) || isPathSeparator(path.charAt(length));
    }

    private static boolean isPathSeparator(char c) {
        return c == '/' || c == File.separatorChar;
    }

    public static boolean pathsEqual(String left, String right) {
        if (left == right) return true;
        if (left == null || right == null) return false;
        return namesEqual(toCanonicalPath(left), toCanonicalPath(right));
    }

    public static boolean namesEqual(String left, String right) {
        if (left == right) return true;
        if (left == null || right == null) return false;
        return SystemInfo.isFileSystemCaseSensitive ? left.equals(right) : left.equalsIgnoreCase(right);
    }

    // BEGIN GENERATED API ADAPTERS
    public static CharSequence getExtension(CharSequence name, String defaultValue) {
        return FileUtilRt.getExtension(name, defaultValue);
    }

    public static String join(String... parts) {
        return String.join(File.separator, parts);
    }

    public static boolean startsWith(String path, String prefix) {
        return startsWith(path, prefix, SystemInfo.isFileSystemCaseSensitive);
    }

    public static boolean startsWith(String path, String prefix, boolean caseSensitive) {
        return startsWith(path, prefix, caseSensitive, false);
    }

    public static String toCanonicalPath(String path, char separator, boolean removeTrailingSlash) {
        return FileUtilRt.toCanonicalPath(path, separator, removeTrailingSlash);
    }

    public static String toSystemDependentName(String path) {
        return FileUtilRt.toSystemDependentName(path);
    }

    public static String toSystemDependentName(String path, char separator) {
        return FileUtilRt.toSystemDependentName(path, separator);
    }
    // END GENERATED API ADAPTERS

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

    public static boolean extensionEquals(String name, String extension) { return FileUtilRt.extensionEquals(name, extension); }
    public static boolean isUnixAbsolutePath(String path) { return path.startsWith("/"); }
    public static boolean isWindowsAbsolutePath(String path) {
        return path.startsWith("\\\\") || path.length() >= 3 && Character.isLetter(path.charAt(0))
                && path.charAt(1) == ':' && (path.charAt(2) == '/' || path.charAt(2) == '\\');
    }
    public static boolean isAbsolutePlatformIndependent(String path) { return isUnixAbsolutePath(path) || isWindowsAbsolutePath(path); }
    public static String normalize(String path) {
        String value = toSystemIndependentName(path);
        String collapsed = value.replaceAll("/{2,}", "/");
        return SystemInfo.isWindows && value.startsWith("//") ? "/" + collapsed : collapsed;
    }
    public static String getRelativePath(String base, String file, char separator) {
        return getRelativePath(base, file, separator, SystemInfo.isFileSystemCaseSensitive);
    }
    public static String getRelativePath(String base, String file, char separator, boolean caseSensitive) {
        String from = base.replace(separator, '/');
        String to = file.replace(separator, '/');
        if (from.startsWith("/") != to.startsWith("/")) return null;
        String[] source = toCanonicalPath(from).split("/");
        String[] target = toCanonicalPath(to).split("/");
        int common = 0;
        while (common < source.length && common < target.length &&
                (caseSensitive ? source[common].equals(target[common]) : source[common].equalsIgnoreCase(target[common]))) common++;
        if (common == 0 && (isWindowsAbsolutePath(from) || isWindowsAbsolutePath(to))) return null;
        var parts = new ArrayList<String>();
        for (int i = common; i < source.length; i++) if (!source[i].isEmpty()) parts.add("..");
        for (int i = common; i < target.length; i++) if (!target[i].isEmpty()) parts.add(target[i]);
        return parts.isEmpty() ? "." : String.join(String.valueOf(separator), parts);
    }
    public static String sanitizeFileName(String name) { return sanitizeFileName(name, true); }
    public static String sanitizeFileName(String name, boolean strict) { return sanitizeFileName(name, strict, "_"); }
    public static String sanitizeFileName(String name, boolean strict, String replacement) {
        var result = new StringBuilder();
        for (char c : name.toCharArray()) {
            boolean valid = strict ? Character.isLetterOrDigit(c) || c == '_'
                    : Character.isJavaIdentifierPart(c) || " @-".indexOf(c) >= 0;
            if (valid && c > 0 && c < 255) result.append(c);
            else result.append(replacement);
        }
        return result.toString();
    }
    public static String getTempDirectory() { return System.getProperty("java.io.tmpdir"); }
    public static boolean createDirectory(File dir) { return dir.isDirectory() || dir.mkdirs() || dir.isDirectory(); }
    public static boolean createParentDirs(File file) {
        File parent = file.getParentFile();
        return parent == null || createDirectory(parent);
    }
    public static boolean createIfNotExists(File file) {
        try { return file.isFile() || createParentDirs(file) && (file.createNewFile() || file.isFile()); }
        catch (IOException failure) { return false; }
    }
    public static boolean createIfDoesntExist(File file) { return createIfNotExists(file); }
    public static File createTempFile(String prefix, String suffix) throws IOException {
        return createTempFile(prefix, suffix, true);
    }
    public static File createTempFile(String prefix, String suffix, boolean deleteOnExit) throws IOException {
        return createTempFile(new File(getTempDirectory()), prefix, suffix, true, deleteOnExit);
    }
    public static File createTempFile(File dir, String prefix, String suffix) throws IOException {
        return createTempFile(dir, prefix, suffix, true);
    }
    public static File createTempFile(File dir, String prefix, String suffix, boolean create) throws IOException {
        return createTempFile(dir, prefix, suffix, create, true);
    }
    public static File createTempFile(File dir, String prefix, String suffix, boolean create, boolean deleteOnExit) throws IOException {
        var path = Files.createTempFile(Files.createDirectories(dir.toPath()), prefix, suffix);
        if (!create) Files.delete(path);
        if (deleteOnExit) path.toFile().deleteOnExit();
        return path.toFile();
    }
    public static File createTempDirectory(String prefix, String suffix) throws IOException {
        return createTempDirectory(prefix, suffix, true);
    }
    public static File createTempDirectory(String prefix, String suffix, boolean deleteOnExit) throws IOException {
        return createTempDirectory(new File(getTempDirectory()), prefix, suffix, deleteOnExit);
    }
    public static File createTempDirectory(File dir, String prefix, String suffix) throws IOException {
        return createTempDirectory(dir, prefix, suffix, true);
    }
    public static File createTempDirectory(File dir, String prefix, String suffix, boolean deleteOnExit) throws IOException {
        String name = prefix + java.util.UUID.randomUUID() + (suffix == null ? "" : suffix);
        if (name.contains("/") || name.contains("\\")) throw new IOException("Invalid temporary directory name");
        File created = Files.createDirectory(Files.createDirectories(dir.toPath()).resolve(name)).toFile();
        if (deleteOnExit) created.deleteOnExit();
        return created;
    }
    public static byte[] loadFileBytes(File file) throws IOException { return Files.readAllBytes(file.toPath()); }
    public static String loadFileOrNull(String path) { return loadFileOrNull(new File(path)); }
    public static String loadFileOrNull(File file) {
        try { return loadFile(file); }
        catch (IOException failure) { return null; }
    }
    public static String loadFile(File file) throws IOException { return loadFile(file, false); }
    public static String loadFile(File file, boolean convert) throws IOException { return loadFile(file, null, convert); }
    public static String loadFile(File file, String encoding) throws IOException { return loadFile(file, encoding, false); }
    public static String loadFile(File file, Charset charset) throws IOException {
        return Files.readString(file.toPath(), charset == null ? Charset.defaultCharset() : charset);
    }
    public static String loadFile(File file, String encoding, boolean convert) throws IOException {
        String text = loadFile(file, encoding == null ? Charset.defaultCharset() : Charset.forName(encoding));
        return convert ? StringUtil.convertLineSeparators(text) : text;
    }
    public static char[] loadFileText(File file) throws IOException { return loadFile(file).toCharArray(); }
    public static char[] loadFileText(File file, String encoding) throws IOException { return loadFile(file, encoding).toCharArray(); }
    public static char[] loadFileText(File file, Charset charset) throws IOException { return loadFile(file, charset).toCharArray(); }
    public static List<String> loadLines(String path) throws IOException { return loadLines(new File(path)); }
    public static List<String> loadLines(String path, String encoding) throws IOException { return loadLines(new File(path), encoding); }
    public static List<String> loadLines(File file) throws IOException { return loadLines(file, null); }
    public static List<String> loadLines(File file, String encoding) throws IOException {
        return Files.readAllLines(file.toPath(), encoding == null ? Charset.defaultCharset() : Charset.forName(encoding));
    }
    public static List<String> loadLines(BufferedReader reader) throws IOException {
        var lines = new ArrayList<String>();
        for (String line; (line = reader.readLine()) != null; ) lines.add(line);
        return lines;
    }
    public static void writeToFile(File file, String text) throws IOException { writeToFile(file, text, StandardCharsets.UTF_8); }
    public static void writeToFile(File file, String text, Charset charset) throws IOException { writeToFile(file, text.getBytes(charset)); }
    public static void writeToFile(File file, String text, boolean append) throws IOException {
        writeToFile(file, text.getBytes(StandardCharsets.UTF_8), append);
    }
    public static void appendToFile(File file, String text) throws IOException { writeToFile(file, text, true); }
    public static void writeToFile(File file, byte[] bytes) throws IOException { writeToFile(file, bytes, false); }
    public static void writeToFile(File file, byte[] bytes, boolean append) throws IOException {
        Files.createDirectories(file.toPath().toAbsolutePath().getParent());
        Files.write(file.toPath(), bytes, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING);
    }
    public static void writeToFile(File file, byte[] bytes, int offset, int length) throws IOException {
        java.util.Objects.checkFromIndexSize(offset, length, bytes.length);
        writeToFile(file, java.util.Arrays.copyOfRange(bytes, offset, offset + length));
    }
}
