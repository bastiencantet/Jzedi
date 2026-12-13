package com.intellij.openapi.vfs.newvfs;

public interface CachingVirtualFileSystem {
    void refreshWithoutFileWatcher(boolean asynchronous);
}
