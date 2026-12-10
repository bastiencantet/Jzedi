package com.intellij.openapi.vfs.newvfs.events;

import com.intellij.openapi.vfs.VirtualFile;

public abstract class VFileEvent {
    private final Object requestor;
    protected VFileEvent(Object requestor) { this.requestor = requestor; }
    public Object getRequestor() { return requestor; }
    public abstract VirtualFile getFile();
    public String getPath() { return getFile().getPath(); }
}
