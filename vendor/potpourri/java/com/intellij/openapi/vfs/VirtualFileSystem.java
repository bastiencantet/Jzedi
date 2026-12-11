package com.intellij.openapi.vfs;

import java.nio.file.Path;

public abstract class VirtualFileSystem {
    private static final VirtualFileSystem MEMORY = new VirtualFileSystem() {
        @Override public String getProtocol() { return "mock"; }
        @Override public VirtualFile findFileByPath(String path) { return null; }
    };

    public static VirtualFileSystem inMemory() { return MEMORY; }
    public abstract String getProtocol();
    public abstract VirtualFile findFileByPath(String path);
    public VirtualFile refreshAndFindFileByPath(String path) { return findFileByPath(path); }
    public Path getNioPath(VirtualFile file) { return null; }
}
