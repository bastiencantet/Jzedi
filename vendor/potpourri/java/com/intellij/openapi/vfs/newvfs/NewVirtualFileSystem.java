package com.intellij.openapi.vfs.newvfs;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileSystem;

public abstract class NewVirtualFileSystem extends VirtualFileSystem
        implements FileSystemInterface, CachingVirtualFileSystem {
    public abstract VirtualFile findFileByPathIfCached(String path);
    public abstract void refresh(boolean asynchronous);
    @Override public void refreshWithoutFileWatcher(boolean asynchronous) { refresh(asynchronous); }
    public boolean isReadOnly() { return true; }
}
