package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.PathsList;

public interface OrderRootsEnumerator {
    VirtualFile[] getRoots();
    String[] getUrls();
    PathsList getPathsList();
    void collectPaths(PathsList list);
    OrderRootsEnumerator usingCache();
    OrderRootsEnumerator withoutSelfModuleOutput();
}
