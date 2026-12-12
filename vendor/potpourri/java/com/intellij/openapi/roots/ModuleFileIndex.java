package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;

public interface ModuleFileIndex {
    boolean isInTestSourceContent(VirtualFile file);
}
