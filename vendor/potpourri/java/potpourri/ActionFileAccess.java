package potpourri;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** File chooser grants are local to the one-shot action worker. */
public final class ActionFileAccess {
    static final int ROOTS_FLAG = 0x80;
    static final int ROOT_LIMIT = 32;
    private static volatile boolean actionWorker;

    private ActionFileAccess() {}

    static void enterActionWorker() {
        actionWorker = true;
    }

    public static void revokeChooserRoots() {
        ActionQueue.setReadRoots(List.of());
    }

    private static List<Path> readRoots() {
        var roots = ActionQueue.readRoots();
        return roots == null && actionWorker ? List.of() : roots;
    }

    static List<Path> canonicalRoots(List<Path> requested) throws IOException {
        var result = new ArrayList<Path>(requested.size());
        for (Path root : requested) {
            if (!root.isAbsolute() || !root.equals(root.toRealPath())) throw denied(root);
            result.add(root);
        }
        return List.copyOf(result);
    }

    static boolean hasActionContext() {
        return actionWorker || ActionQueue.readRoots() != null;
    }

    static void authorize(List<Path> approved) {
        ActionQueue.setReadRoots(approved);
    }

    static void require(Path path, List<Path> approved) throws AccessDeniedException {
        if (!path.isAbsolute() || !path.equals(path.normalize()) || approved.stream().noneMatch(path::startsWith)) {
            throw denied(path);
        }
    }

    public static void checkLookup(Path path) throws IOException {
        var approved = readRoots();
        if (approved == null) return;
        require(path, approved);
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !path.equals(path.toRealPath())) throw denied(path);
    }

    public static void checkPreview(VirtualFile file) throws IOException {
        var approved = readRoots();
        if (approved == null || file instanceof LightVirtualFile) return;
        if (!file.isInLocalFileSystem()) throw new AccessDeniedException(file.getUrl());
        Path path = file.toNioPath();
        require(path, approved);
        if (!path.equals(path.toRealPath())) throw denied(path);
    }

    public static InputStream openPreview(VirtualFile file) throws IOException {
        var approved = readRoots();
        if (approved == null || file instanceof LightVirtualFile) return file.getInputStream();
        if (!file.isInLocalFileSystem()) throw new AccessDeniedException(file.getUrl());
        return openLocal(file.toNioPath(), approved);
    }

    /** Called only with the verified result of a host selection. Does not grant lookup on any other path. */
    static InputStream openConfirmedFile(Path selected) throws IOException {
        return openLocal(selected, List.of(selected));
    }

    private static InputStream openLocal(Path path, List<Path> approved) throws IOException {
        require(path, approved);
        Path root = approved.stream().filter(path::startsWith)
                .max(Comparator.comparingInt(Path::getNameCount)).orElseThrow();
        Path anchor = path.equals(root) && !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                ? root.getParent() : root;
        if (anchor == null || path.equals(anchor) || !anchor.equals(anchor.toRealPath())) throw denied(path);
        var key = Files.readAttributes(anchor, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey();
        try (var stream = Files.newDirectoryStream(anchor)) {
            if (!(stream instanceof SecureDirectoryStream<Path> directory) || key == null
                    || !anchor.equals(anchor.toRealPath())
                    || !key.equals(directory.getFileAttributeView(BasicFileAttributeView.class).readAttributes().fileKey())) {
                throw denied(path);
            }
            return openBelow(directory, anchor.relativize(path), path);
        }
    }

    private static InputStream openBelow(SecureDirectoryStream<Path> directory, Path relative, Path path)
            throws IOException {
        SecureDirectoryStream<Path> current = directory;
        try {
            for (int i = 0; i < relative.getNameCount() - 1; i++) {
                var parent = current;
                current = parent.newDirectoryStream(relative.getName(i), LinkOption.NOFOLLOW_LINKS);
                if (parent != directory) parent.close();
            }
            Path leaf = relative.getFileName();
            var attributes = current.getFileAttributeView(leaf, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.readAttributes().isRegularFile()) throw denied(path);
            return Channels.newInputStream(current.newByteChannel(leaf,
                    Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)));
        } finally {
            if (current != directory) current.close();
        }
    }

    private static AccessDeniedException denied(Path path) {
        return new AccessDeniedException(path.toString(), null, "File is outside the authorized chooser roots or is unsafe to open");
    }
}
