package com.intellij.testFramework;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.vfs.VirtualFile;

public abstract class LightVirtualFileBase extends VirtualFile {
    private final String name;
    private final FileType type;
    private final long stamp;
    private volatile boolean writable = true;
    private volatile VirtualFile original;

    protected LightVirtualFileBase(String name, FileType type, long stamp) {
        this.name = name;
        this.type = type == null ? UnknownFileType.INSTANCE : type;
        this.stamp = stamp;
    }

    public VirtualFile getOriginalFile() { return original; }
    public void setOriginalFile(VirtualFile original) {
        if (original == this) throw new IllegalArgumentException("The original file must be distinct");
        this.original = original;
    }

    public String getName() { return name; }
    public VirtualFile getParent() { return null; }
    public String getPath() {
        var parent = getParent();
        return (parent == null ? "" : parent.getPath()) + "/" + name;
    }
    public String getUrl() { return "mock://" + getPath(); }
    public FileType getFileType() { return type; }
    public boolean isInLocalFileSystem() { return false; }
    public boolean isWritable() { return writable; }
    public void setWritable(boolean value) { writable = value; }
    public long getModificationStamp() { return stamp; }
}
