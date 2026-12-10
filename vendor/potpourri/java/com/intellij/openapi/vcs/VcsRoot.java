package com.intellij.openapi.vcs;

import com.intellij.openapi.vfs.VirtualFile;

public final class VcsRoot {
    private final AbstractVcs vcs;
    private final VirtualFile path;

    public VcsRoot(AbstractVcs vcs, VirtualFile path) {
        this.vcs = vcs;
        this.path = path;
    }

    public AbstractVcs getVcs() { return vcs; }
    public VirtualFile getPath() { return path; }
}
