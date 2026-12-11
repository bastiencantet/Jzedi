package com.intellij.openapi.vfs;

public final class StandardFileSystems {
    private StandardFileSystems() {}
    public static VirtualFileSystem local() { return LocalFileSystem.getInstance(); }
    public static VirtualFileSystem jar() { return JarFileSystem.getInstance(); }
}
