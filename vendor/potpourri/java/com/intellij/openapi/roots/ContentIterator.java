package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;

@FunctionalInterface
public interface ContentIterator {
    boolean processFile(VirtualFile file);
}
