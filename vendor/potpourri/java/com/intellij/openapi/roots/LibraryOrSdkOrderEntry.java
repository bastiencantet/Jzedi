package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;

public interface LibraryOrSdkOrderEntry extends OrderEntry {
    VirtualFile[] getRootFiles(OrderRootType type);
    String[] getRootUrls(OrderRootType type);
    @Override default VirtualFile[] getFiles(OrderRootType type) { return getRootFiles(type); }
}
