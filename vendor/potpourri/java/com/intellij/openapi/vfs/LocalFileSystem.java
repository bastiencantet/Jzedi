package com.intellij.openapi.vfs;

import com.intellij.openapi.application.ApplicationManager;
import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class LocalFileSystem {
    public static LocalFileSystem getInstance() {
        return ApplicationManager.getApplication().getService(LocalFileSystem.class);
    }

    public VirtualFile findFileByPath(String path) {
        try {
            return VirtualFileManager.getInstance().findFileByNioPath(Path.of(path));
        } catch (InvalidPathException invalid) {
            return null;
        }
    }

    public VirtualFile findFileByIoFile(File file) {
        return VirtualFileManager.getInstance().findFileByNioPath(file.toPath());
    }
}
