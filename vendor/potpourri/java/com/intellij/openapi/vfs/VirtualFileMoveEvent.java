package com.intellij.openapi.vfs;

public final class VirtualFileMoveEvent extends VirtualFileEvent {
    private final VirtualFile oldParent;
    private final VirtualFile newParent;

    public VirtualFileMoveEvent(Object requestor, VirtualFile file, VirtualFile oldParent, VirtualFile newParent) {
        super(requestor, file);
        this.oldParent = oldParent;
        this.newParent = newParent;
    }

    public VirtualFile getOldParent() { return oldParent; }
    public VirtualFile getNewParent() { return newParent; }
}
