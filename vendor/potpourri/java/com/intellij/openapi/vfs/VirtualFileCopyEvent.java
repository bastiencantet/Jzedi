package com.intellij.openapi.vfs;

public final class VirtualFileCopyEvent extends VirtualFileEvent {
    private final VirtualFile original;

    public VirtualFileCopyEvent(Object requestor, VirtualFile original, VirtualFile copy) {
        super(requestor, copy);
        this.original = original;
    }

    public VirtualFile getOriginalFile() { return original; }
}
