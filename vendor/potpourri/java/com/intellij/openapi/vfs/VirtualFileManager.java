package com.intellij.openapi.vfs;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.util.io.URLUtil;
import com.intellij.util.messages.Topic;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.WeakHashMap;

public final class VirtualFileManager {
    public static final Topic<BulkFileListener> VFS_CHANGES =
        new Topic<>(BulkFileListener.class, Topic.BroadcastDirection.TO_CHILDREN);
    public static final ModificationTracker VFS_STRUCTURE_MODIFICATIONS =
            () -> getInstance().getStructureModificationCount();
    private final WeakHashMap<Path, FileTime> watchedDirectories = new WeakHashMap<>();
    private long structureModificationCount;
    private final WeakHashMap<Path, WeakReference<VirtualFile>> files = new WeakHashMap<>();

    public static VirtualFileManager getInstance() {
        return ApplicationManager.getApplication().getService(VirtualFileManager.class);
    }

    public static String constructUrl(String protocol, String path) {
        return Objects.requireNonNull(protocol) + URLUtil.SCHEME_SEPARATOR + Objects.requireNonNull(path);
    }

    public void addAsyncFileListener(kotlinx.coroutines.CoroutineScope scope, AsyncFileListener listener) {
        ApplicationManager.getApplication().getMessageBus().connect(scope).subscribe(VFS_CHANGES, changes(listener));
    }

    public void addAsyncFileListener(AsyncFileListener listener, Disposable parent) {
        ApplicationManager.getApplication().getMessageBus().connect(parent).subscribe(VFS_CHANGES, changes(listener));
    }

    private static BulkFileListener changes(AsyncFileListener listener) {
        return new BulkFileListener() {
            private final IdentityHashMap<List<? extends VFileEvent>, AsyncFileListener.ChangeApplier> staged =
                    new IdentityHashMap<>();

            @Override public void before(List<? extends VFileEvent> events) {
                var applier = listener.prepareChange(events);
                if (applier == null) return;
                applier.beforeVfsChange();
                synchronized (staged) {
                    staged.put(events, applier);
                }
            }

            @Override public void after(List<? extends VFileEvent> events) {
                AsyncFileListener.ChangeApplier applier;
                synchronized (staged) {
                    applier = staged.remove(events);
                }
                if (applier != null) applier.afterVfsChange();
            }
        };
    }

    public VirtualFile findFileByUrl(String url) {
        if (url == null) return null;
        if (url.startsWith("jar:///") && !url.startsWith("jar:////")) {
            String path = url.substring("jar://".length());
            var file = JarFileSystem.getInstance().findFileByPath(path);
            if (file != null || !path.contains("%")) return file;
            try { return JarFileSystem.getInstance().findFileByPath(java.net.URI.create("file:" + path).getPath()); }
            catch (IllegalArgumentException invalid) { return null; }
        }
        if (!url.startsWith("file:///") || url.startsWith("file:////")) return null;
        try {
            // Decode once before looking up the file. A literal "%20" sibling is a
            // distinct file and must never take the place of a missing space.
            if (url.contains("%")) {
                try {
                    return findFileByNioPath(Path.of(java.net.URI.create(url)));
                } catch (IllegalArgumentException notEncoded) {
                    // Existing VFS callers can also pass a raw local path.
                }
            }
            return findFileByNioPath(Path.of(url.substring("file://".length())));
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
            private final String url = local.toUri().toASCIIString();
            @Override public String getUrl() { return url; }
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
            @Override public VirtualFile[] getChildren() {
                if (!Files.isDirectory(local, LinkOption.NOFOLLOW_LINKS)) return EMPTY_ARRAY;
                var children = new ArrayList<VirtualFile>();
                try (var entries = Files.newDirectoryStream(local)) {
                    int visited = 0;
                    for (Path child : entries) {
                        com.intellij.openapi.progress.ProgressManager.checkCanceled();
                        if (++visited > VfsUtilCore.VISIT_LIMIT)
                            throw new IllegalStateException("Virtual directory exceeds the entry limit");
                        if (Files.isSymbolicLink(child)) continue;
                        var item = findFileByNioPath(child);
                        if (item != null) children.add(item);
                    }
                } catch (IOException failure) {
                    throw new java.io.UncheckedIOException("Could not list " + local, failure);
                }
                return children.toArray(VirtualFile[]::new);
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
        if (file.isDirectory()) watchedDirectories.putIfAbsent(local, directoryStamp(local));
        files.put(local, new WeakReference<>(file));
        return file;
    }

    public synchronized long getStructureModificationCount() {
        for (var entry : watchedDirectories.entrySet()) {
            Path directory = entry.getKey();
            if (directory == null) continue;
            var stamp = directoryStamp(directory);
            if (!java.util.Objects.equals(entry.getValue(), stamp)) {
                entry.setValue(stamp);
                structureModificationCount++;
            }
        }
        return structureModificationCount;
    }

    private static FileTime directoryStamp(Path directory) {
        try {
            var attributes = Files.readAttributes(directory, java.nio.file.attribute.BasicFileAttributes.class);
            return attributes.isDirectory() ? attributes.lastModifiedTime() : null;
        } catch (IOException unavailable) {
            return null;
        }
    }
}
