package com.intellij.openapi.vfs;

import java.io.File;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class VfsUtil {
    private VfsUtil() {}
    public static VirtualFile findFile(Path path, boolean refreshIfNeeded) {
        return findLocalFile(path.toAbsolutePath().toString(), refreshIfNeeded);
    }

    public static VirtualFile findFileByIoFile(File file, boolean refreshIfNeeded) {
        return findLocalFile(file.getAbsolutePath(), refreshIfNeeded);
    }

    private static VirtualFile findLocalFile(String path, boolean refreshIfNeeded) {
        var local = LocalFileSystem.getInstance();
        var file = local.findFileByPath(path);
        if (refreshIfNeeded && (file == null || !file.isValid())) {
            return local.refreshAndFindFileByPath(path);
        }
        return file;
    }

    public static VirtualFile findFileByURL(URL url) {
        try {
            if (url.getQuery() != null || url.getRef() != null) return null;
            if ("file".equals(url.getProtocol())) {
                return VirtualFileManager.getInstance().findFileByNioPath(Path.of(url.toURI()));
            }
            if (!"jar".equals(url.getProtocol())) return null;
            String address = url.getPath();
            int separator = address.indexOf("!/");
            if (separator <= 0) return null;
            URI archive = new URI(address.substring(0, separator));
            if (!"file".equals(archive.getScheme())) return null;
            Path path = Path.of(archive);
            String entry = new URI("file:/entry/" + address.substring(separator + 2))
                    .getPath().substring("/entry/".length());
            return JarFileSystem.getInstance().findFileByPath(path + "!/" + entry);
        } catch (IllegalArgumentException | URISyntaxException invalid) {
            return null;
        }
    }

    public static void saveText(VirtualFile file, String text) throws java.io.IOException {
        if (!(file instanceof com.intellij.testFramework.LightVirtualFile memoryFile))
            throw new java.io.IOException("The bridge can write only temporary virtual files");
        if (text.length() > 1048576) throw new java.io.IOException("Temporary file exceeds bridge limits");
        memoryFile.setContent(VfsUtil.class, text, true);
        potpourri.WindowPool.uiChangeNotifier().run();
    }

    public static void markDirtyAndRefresh(boolean async, boolean recursive, boolean reloadChildren,
                                           VirtualFile... files) {
        // Local metadata and children are read on demand.
        markDirty(recursive, reloadChildren, files);
    }

    public static List<VirtualFile> markDirty(boolean recursive, boolean reloadChildren, VirtualFile... files) {
        // Metadata is queried on demand. Only the supplied roots need to be refreshed.
        return Arrays.stream(files).distinct().toList();
    }
}
