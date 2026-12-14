package com.intellij.openapi.vfs;

import com.intellij.openapi.application.ApplicationManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.zip.ZipFile;

/** Read-only virtual files backed by entries in a local JAR. */
public final class JarFileSystem extends VirtualFileSystem {
    private static final int ENTRY_LIMIT = 2 * 1024 * 1024;
    private static final int MAX_ENTRIES = 50_000;

    public static JarFileSystem getInstance() {
        return ApplicationManager.getApplication().getService(JarFileSystem.class);
    }

    @Override public String getProtocol() { return "jar"; }

    @Override public VirtualFile findFileByPath(String path) {
        int separator = path.indexOf("!/");
        if (separator <= 0) return null;
        String entry = path.substring(separator + 2);
        if (entry.endsWith("/")) entry = entry.substring(0, entry.length() - 1);
        if (!entry.isEmpty()) {
            for (String segment : entry.split("/", -1)) if (!validSegment(segment)) return null;
        }
        try {
            Path archive = Path.of(path.substring(0, separator));
            if (!archive.isAbsolute() || !Files.isRegularFile(archive)) return null;
            return find(archive.normalize(), entry);
        } catch (IOException | InvalidPathException unavailable) {
            return null;
        }
    }

    private static boolean validSegment(String name) {
        return !name.isEmpty() && !name.equals(".") && !name.equals("..")
                && !name.contains("/") && !name.contains("\\") && name.indexOf('\0') < 0;
    }

    private VirtualFile find(Path archive, String name) throws IOException {
        try (var jar = new ZipFile(archive.toFile())) {
            if (jar.size() > MAX_ENTRIES) return null;
            if (name.isEmpty()) return new Entry(archive, name, true, 0);
            var file = jar.getEntry(name);
            if (file != null) return new Entry(archive, name, file.isDirectory(), file.getSize());
            if (jar.stream().anyMatch(candidate -> candidate.getName().startsWith(name + "/"))) {
                return new Entry(archive, name, true, 0);
            }
            return null;
        }
    }

    private final class Entry extends VirtualFile {
        private final Path archive;
        private final String name;
        private final boolean directory;
        private final long size;

        Entry(Path archive, String name, boolean directory, long size) {
            this.archive = archive;
            this.name = name;
            this.directory = directory;
            this.size = size;
        }

        @Override public String getName() {
            return name.isEmpty() ? archive.getFileName().toString() : name.substring(name.lastIndexOf('/') + 1);
        }
        @Override public String getPath() { return archive + "!/" + name; }
        @Override public String getUrl() {
            try {
                String path = new java.net.URI(null, null, "/" + name, null).getRawPath();
                return "jar://" + archive.toUri().getRawPath() + "!" + path;
            } catch (java.net.URISyntaxException invalid) {
                throw new IllegalStateException("Invalid JAR resource URL", invalid);
            }
        }
        @Override public boolean isInLocalFileSystem() { return false; }
        @Override public Path toNioPath() { throw new UnsupportedOperationException("JAR entries are virtual files"); }
        @Override public VirtualFileSystem getFileSystem() { return JarFileSystem.this; }
        @Override public boolean equals(Object other) {
            return other instanceof Entry entry && entry.getFileSystem() == JarFileSystem.this
                    && archive.equals(entry.archive) && name.equals(entry.name);
        }

        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(JarFileSystem.this) + archive.hashCode()) + name.hashCode();
        }

        @Override public boolean isDirectory() { return directory; }
        @Override public boolean isValid() { return Files.isRegularFile(archive); }
        @Override public long getLength() { return size; }
        @Override public long getModificationStamp() {
            try { return Files.getLastModifiedTime(archive).toMillis(); }
            catch (IOException unavailable) { return -1; }
        }
        @Override public VirtualFile getParent() {
            if (name.isEmpty()) return null;
            int slash = name.lastIndexOf('/');
            return new Entry(archive, slash == -1 ? "" : name.substring(0, slash), true, 0);
        }
        @Override public VirtualFile findChild(String child) {
            if (!directory || !validSegment(child)) return null;
            try { return find(archive, name.isEmpty() ? child : name + "/" + child); }
            catch (IOException unavailable) { return null; }
        }
        @Override public VirtualFile[] getChildren() {
            if (!directory) return EMPTY_ARRAY;
            try (var jar = new ZipFile(archive.toFile())) {
                if (jar.size() > MAX_ENTRIES) return EMPTY_ARRAY;
                String prefix = name.isEmpty() ? "" : name + "/";
                var names = new LinkedHashSet<String>();
                var values = new ArrayList<VirtualFile>();
                var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    var entry = entries.nextElement();
                    if (!entry.getName().startsWith(prefix)) continue;
                    String remaining = entry.getName().substring(prefix.length());
                    int slash = remaining.indexOf('/');
                    String child = slash == -1 ? remaining : remaining.substring(0, slash);
                    if (validSegment(child) && names.add(child)) {
                        boolean folder = slash >= 0 || entry.isDirectory();
                        values.add(new Entry(archive, prefix + child, folder, folder ? 0 : entry.getSize()));
                    }
                }
                return values.toArray(VirtualFile[]::new);
            } catch (IOException unavailable) {
                return EMPTY_ARRAY;
            }
        }
        @Override public InputStream getInputStream() throws IOException {
            if (directory || size < 0 || size > ENTRY_LIMIT) throw new IOException("Invalid JAR file entry size");
            try (var jar = new ZipFile(archive.toFile())) {
                var entry = jar.getEntry(name);
                if (entry == null || entry.getSize() != size) throw new IOException("JAR file entry changed");
                try (var input = jar.getInputStream(entry)) {
                    byte[] data = input.readNBytes(ENTRY_LIMIT + 1);
                    if (data.length != size) throw new IOException("Invalid JAR file contents");
                    return new ByteArrayInputStream(data);
                }
            }
        }
    }
}
