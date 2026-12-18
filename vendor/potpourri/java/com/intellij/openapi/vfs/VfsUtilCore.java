package com.intellij.openapi.vfs;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.io.FileUtilRt;
import com.intellij.util.io.URLUtil;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class VfsUtilCore {
    static final int VISIT_LIMIT = 20_000;
    private static final int MAX_DEPTH = 128;

    private VfsUtilCore() {}

    public static boolean isAncestor(VirtualFile ancestor, VirtualFile file, boolean strict) {
        if (!sameFileSystem(ancestor, file)) return false;
        for (var parent = strict ? file.getParent() : file; parent != null; parent = parent.getParent()) {
            if (parent.equals(ancestor)) return true;
        }
        return false;
    }

    public static String getRelativePath(VirtualFile file, VirtualFile ancestor, char separator) {
        if (!sameFileSystem(file, ancestor)) return null;
        var components = new ArrayDeque<CharSequence>();
        for (var parent = file; parent != null; parent = parent.getParent()) {
            if (parent.equals(ancestor)) return String.join(String.valueOf(separator), components);
            components.addFirst(parent.getNameSequence());
        }
        return null;
    }

    public static String findRelativePath(VirtualFile source, VirtualFile target, char separator) {
        if (!sameFileSystem(source, target)) return null;
        var base = source.isDirectory() ? source : source.getParent();
        if (base == null) return null;
        var common = getCommonAncestor(base, target);
        if (common == null) return null;

        var components = new ArrayDeque<CharSequence>();
        for (var current = base; !current.equals(common); current = current.getParent()) {
            components.addLast("..");
        }
        String downward = getRelativePath(target, common, separator);
        if (downward == null) return null;
        if (!downward.isEmpty()) components.addLast(downward);
        return String.join(String.valueOf(separator), components);
    }

    public static VirtualFile getCommonAncestor(VirtualFile first, VirtualFile second) {
        if (!sameFileSystem(first, second)) return null;
        var ancestors = new HashSet<VirtualFile>();
        for (var parent = first; parent != null; parent = parent.getParent()) {
            ancestors.add(parent);
        }
        for (var parent = second; parent != null; parent = parent.getParent()) {
            if (ancestors.contains(parent)) return parent;
        }
        return null;
    }

    private static boolean sameFileSystem(VirtualFile first, VirtualFile second) {
        return first.getFileSystem().equals(second.getFileSystem());
    }

    public static VirtualFile getRootFile(VirtualFile file) {
        for (var parent = file.getParent(); parent != null; parent = parent.getParent()) {
            file = parent;
        }
        return file;
    }

    public static boolean isUnder(VirtualFile file, Set<? extends VirtualFile> roots) {
        if (roots == null || roots.isEmpty()) return false;
        for (var parent = file; parent != null; parent = parent.getParent()) {
            if (roots.contains(parent)) return true;
        }
        return false;
    }

    public static boolean isUnder(String url, Collection<String> roots) {
        if (roots == null) return false;
        for (var root : roots) {
            if (isEqualOrAncestor(root, url)) return true;
        }
        return false;
    }

    public static boolean isEqualOrAncestor(String ancestorUrl, String url) {
        if (url.equals(ancestorUrl)) return true;
        String prefix = ancestorUrl.endsWith("/") ? ancestorUrl : ancestorUrl + "/";
        return url.startsWith(prefix);
    }

    public static String pathToUrl(String path) {
        return VirtualFileManager.constructUrl("file", FileUtilRt.toSystemIndependentName(path));
    }

    public static String fileToUrl(File file) {
        return pathToUrl(file.getPath());
    }

    public static VirtualFile[] toVirtualFileArray(Collection<? extends VirtualFile> files) {
        return files.toArray(VirtualFile.EMPTY_ARRAY);
    }

    public static boolean hasInvalidFiles(Iterable<? extends VirtualFile> files) {
        for (var file : files) {
            if (!file.isValid()) return true;
        }
        return false;
    }

    // BEGIN GENERATED API ADAPTERS
    public static String getRelativePath(com.intellij.openapi.vfs.VirtualFile file, com.intellij.openapi.vfs.VirtualFile ancestor) {
        return getRelativePath(file, ancestor, '/');
    }

    public static boolean isAncestor(java.io.File ancestor, java.io.File file, boolean strict) {
        return FileUtil.isAncestor(ancestor, file, strict);
    }

    public static String urlToPath(String url) {
        return URLUtil.urlToPath(url);
    }
    // END GENERATED API ADAPTERS

    public static VirtualFileVisitor.Result visitChildrenRecursively(VirtualFile file, VirtualFileVisitor<?> visitor) {
        return new Traversal<>(visitor).visit(Objects.requireNonNull(file), 0);
    }

    public static <E extends Exception> VirtualFileVisitor.Result visitChildrenRecursively(
            VirtualFile file, VirtualFileVisitor<?> visitor, Class<E> exception) throws E {
        try {
            return visitChildrenRecursively(file, visitor);
        } catch (VirtualFileVisitor.VisitorException failure) {
            if (exception.isInstance(failure.getCause())) throw exception.cast(failure.getCause());
            throw failure;
        }
    }

    private static final class Traversal<T> {
        private final VirtualFileVisitor<T> visitor;
        private int visited;

        Traversal(VirtualFileVisitor<T> visitor) { this.visitor = Objects.requireNonNull(visitor); }

        VirtualFileVisitor.Result visit(VirtualFile file, int depth) {
            ProgressManager.checkCanceled();
            if (++visited > VISIT_LIMIT || depth > MAX_DEPTH)
                throw new IllegalStateException("Virtual file traversal exceeds its limit");

            T inherited = visitor.getCurrentValue();
            try {
                boolean visible = depth != 0 || visitor.visitsRoot();
                if (visible) {
                    var result = visitor.visitFileEx(file);
                    if (result.skipChildren) return result;
                }
                if (file.isValid() && visitor.mayDescend(depth)) {
                    var entries = visitor.getChildrenIterable(file);
                    if (entries == null) entries = Arrays.asList(file.getChildren());
                    for (VirtualFile child : entries) {
                        var result = visit(child, depth + 1);
                        if (result.skipToParent != null && !result.skipToParent.equals(child)) return result;
                    }
                }
                if (visible) visitor.afterChildrenVisited(file);
                return VirtualFileVisitor.CONTINUE;
            } finally {
                visitor.setValueForChildren(inherited);
            }
        }
    }

    public static String toIdeaUrl(String url, boolean stripLocalhost) {
        Objects.requireNonNull(url);
        int separator = url.indexOf(":/");
        int remainder = separator + 2;
        if (separator < 0 || remainder >= url.length()) return url;
        boolean windows = com.intellij.openapi.util.SystemInfo.isWindows;

        if (url.charAt(remainder) != '/') {
            String scheme = url.substring(0, separator);
            String path = url.substring(remainder);
            if (windows) return scheme + "://" + path;
            if (stripLocalhost && scheme.equals("file") && path.startsWith("localhost/")) {
                path = path.substring("localhost/".length());
            }
            return scheme + ":///" + path;
        }

        if (windows && url.startsWith("file:///")) {
            int pathStart = "file:///".length();
            int colon = url.indexOf(':', pathStart);
            int slash = url.indexOf('/', pathStart);
            if (colon >= pathStart && (slash < 0 || colon < slash)) {
                return "file://" + url.substring(pathStart);
            }
        }
        return url;
    }

    public static String convertFromUrl(java.net.URL url) {
        String external = url.toExternalForm();
        try {
            if ("jar".equals(url.getProtocol())) {
                int separator = external.indexOf("!/");
                if (separator > 4) {
                    var archive = java.net.URI.create(external.substring(4, separator));
                    if ("file".equals(archive.getScheme()) && archive.getRawAuthority() == null)
                        return "jar://" + archive.getRawPath() + external.substring(separator);
                }
            } else if ("file".equals(url.getProtocol()) && url.getHost().isEmpty()) {
                return "file://" + url.toURI().getRawPath();
            }
        } catch (IllegalArgumentException | java.net.URISyntaxException invalid) {
            return external;
        }
        return external;
    }

    public static java.io.File virtualToIoFile(VirtualFile file) { return file.toNioPath().toFile(); }

    public static String loadText(VirtualFile file) throws IOException {
        return new String(file.contentsToByteArray(), file.getCharset());
    }

    public static VirtualFile findContainingDirectory(VirtualFile file, CharSequence name) {
        for (var directory = file.getParent(); directory != null; directory = directory.getParent()) {
            if (name.toString().contentEquals(directory.getNameSequence())) return directory;
        }
        return null;
    }
}
