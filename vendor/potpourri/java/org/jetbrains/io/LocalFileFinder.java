package org.jetbrains.io;

import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class LocalFileFinder {
    private LocalFileFinder() {}

    public static VirtualFile findFile(String path) {
        if (path == null) throw new IllegalArgumentException("Expected a local path");
        if (path.startsWith("//") || path.startsWith("\\\\")) return null;
        if (SystemInfo.isWindows && (path.length() < 3 || path.charAt(1) != ':')) return null;
        try {
            Path local = Path.of(path);
            if (!local.isAbsolute()) return null;
            potpourri.ActionFileAccess.checkLookup(local);
        } catch (InvalidPathException invalid) {
            return null;
        } catch (IOException denied) {
            throw new UncheckedIOException(denied);
        }
        return LocalFileSystem.getInstance().findFileByPath(path);
    }
}
