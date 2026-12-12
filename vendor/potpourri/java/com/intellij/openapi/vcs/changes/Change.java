package com.intellij.openapi.vcs.changes;

import com.intellij.openapi.vfs.VirtualFile;

/** A working-tree change with a file that can be inspected. */
public class Change {
    private final VirtualFile file;

    Change(VirtualFile file) { this.file = file; }

    public VirtualFile getVirtualFile() { return file; }
}
