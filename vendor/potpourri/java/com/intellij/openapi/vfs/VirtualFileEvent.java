package com.intellij.openapi.vfs;

public class VirtualFileEvent extends java.util.EventObject {
    private final Object requestor;

    public VirtualFileEvent(Object requestor, VirtualFile file) {
        super(file);
        this.requestor = requestor;
    }

    public Object getRequestor() { return requestor; }
    public VirtualFile getFile() { return (VirtualFile)getSource(); }
    public String getFileName() { return getFile().getName(); }
}
