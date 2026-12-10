package com.intellij.openapi.vfs;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.util.messages.Topic;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

public final class VirtualFileManager {
    public static final Topic<BulkFileListener> VFS_CHANGES =
        new Topic<>(BulkFileListener.class, Topic.BroadcastDirection.TO_CHILDREN);
    private final WeakHashMap<Path, WeakReference<VirtualFile>> files = new WeakHashMap<>();

    public static VirtualFileManager getInstance() {
        return ApplicationManager.getApplication().getService(VirtualFileManager.class);
    }

    public VirtualFile findFileByUrl(String url) {
        if (url == null || !url.startsWith("file:///") || url.startsWith("file:////")) return null;
        try {
            var raw = findFileByNioPath(Path.of(url.substring("file://".length())));
            if (raw != null || !url.contains("%")) return raw;
            return findFileByNioPath(Path.of(java.net.URI.create(url)));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public synchronized VirtualFile findFileByNioPath(Path path) {
        Path local = path.toAbsolutePath().normalize();
        if (!Files.exists(local)) {
            files.remove(local);
            return null;
        }
        var reference = files.get(local);
        var existing = reference == null ? null : reference.get();
        if (existing != null) return existing;
        var file = new VirtualFile() {
            public String getPath() { return local.toString(); }
            public Path toNioPath() { return local; }
            public java.io.InputStream getInputStream() throws java.io.IOException {
                if (!Files.isRegularFile(local)) throw new java.io.IOException("Expected a regular file");
                return Files.newInputStream(local);
            }
            public String getName() { return local.getFileName() == null ? "" : local.getFileName().toString(); }
            public boolean isValid() { return Files.exists(local); }
            public boolean isDirectory() { return Files.isDirectory(local); }
            public long getModificationStamp() {
                try {
                    return Files.getLastModifiedTime(local).to(java.util.concurrent.TimeUnit.NANOSECONDS);
                } catch (java.io.IOException unavailable) {
                    return -1;
                }
            }
            public VirtualFile getParent() {
                var parent = local.getParent();
                return parent == null ? null : findFileByNioPath(parent);
            }
            public VirtualFile findChild(String name) {
                if (!isDirectory() || name.isEmpty() || name.equals(".") || name.equals("..")) return null;
                try {
                    var child = Path.of(name);
                    if (child.isAbsolute() || child.getNameCount() != 1) return null;
                    return findFileByNioPath(local.resolve(child));
                } catch (java.nio.file.InvalidPathException invalid) {
                    return null;
                }
            }
        };
        files.put(local, new WeakReference<>(file));
        return file;
    }
}
