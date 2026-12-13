package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;

public interface FileIndex {
    boolean isInContent(VirtualFile file);
    boolean isInSourceContent(VirtualFile file);
}
