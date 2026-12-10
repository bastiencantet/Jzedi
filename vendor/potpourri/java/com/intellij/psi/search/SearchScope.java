package com.intellij.psi.search;

import com.intellij.openapi.vfs.VirtualFile;

public abstract class SearchScope {
    public abstract boolean contains(VirtualFile file);
}
