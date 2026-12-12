package com.intellij.openapi.vfs;

import com.intellij.openapi.progress.ProgressManager;
import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;

public final class VfsUtilCore {
    static final int VISIT_LIMIT = 20_000;
    private static final int MAX_DEPTH = 128;

    private VfsUtilCore() {}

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
