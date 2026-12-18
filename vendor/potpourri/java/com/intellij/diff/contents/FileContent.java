package com.intellij.diff.contents;

import com.intellij.openapi.vfs.VirtualFile;

public interface FileContent extends DiffContent {
    VirtualFile getFile();
}
