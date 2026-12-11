package com.intellij.openapi.vfs;

import com.intellij.openapi.application.ApplicationManager;
import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class LocalFileSystem extends VirtualFileSystem {
    public static LocalFileSystem getInstance() {
        return ApplicationManager.getApplication().getService(LocalFileSystem.class);
    }

    @Override public String getProtocol() { return "file"; }

    public boolean exists(VirtualFile file) {
        return file != null && getNioPath(file) != null;
    }

    @Override public Path getNioPath(VirtualFile file) {
        return file.getFileSystem() == this && file.isValid() ? file.toNioPath() : null;
    }

    @Override public VirtualFile findFileByPath(String path) {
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
