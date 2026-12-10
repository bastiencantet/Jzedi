package com.intellij.openapi.vfs.newvfs.events;

import com.intellij.openapi.vfs.VirtualFile;

public final class VFileContentChangeEvent extends VFileEvent {
    private final VirtualFile file;
    private final long oldStamp;
    private final long newStamp;

    public VFileContentChangeEvent(Object requestor, VirtualFile file, long oldStamp, long newStamp) {
        super(requestor);
        this.file = file;
        this.oldStamp = oldStamp;
        this.newStamp = newStamp;
    }

    @Override public VirtualFile getFile() { return file; }
    public long getOldModificationStamp() { return oldStamp; }
    public long getNewModificationStamp() { return newStamp; }
}
