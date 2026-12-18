package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;

public interface ContentFolder extends Synthetic {
    VirtualFile getFile();
    ContentEntry getContentEntry();
    String getUrl();
}
