package com.intellij.openapi.vfs.newvfs;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWithId;
import java.io.IOException;
import java.util.Collection;

/** A provider-backed entry. Plain editor snapshots deliberately do not have a persistent ID. */
public abstract class NewVirtualFile extends VirtualFile implements VirtualFileWithId {
    @Override public abstract NewVirtualFileSystem getFileSystem();
    @Override public abstract NewVirtualFile getParent();
    @Override public abstract NewVirtualFile getCanonicalFile();
    @Override public abstract NewVirtualFile findChild(String name);
    public abstract NewVirtualFile refreshAndFindChild(String name);
    public abstract NewVirtualFile findChildIfCached(String name);
    public abstract void setTimeStamp(long timestamp) throws IOException;
    @Override public abstract CharSequence getNameSequence();
    @Override public abstract int getId();
    @Override public abstract void setWritable(boolean writable) throws IOException;
    public abstract void markDirty();
    public abstract void markDirtyRecursively();
    public abstract boolean isDirty();
    public abstract boolean isOffline();
    public abstract void setOffline(boolean offline);
    public abstract void markClean();
    public boolean allChildrenLoaded() { return false; }
    public abstract Collection<VirtualFile> getCachedChildren();
    public abstract Iterable<VirtualFile> iterInDbChildren();
    public Iterable<VirtualFile> iterInDbChildrenWithoutLoadingVfsFromOtherProjects() {
        return iterInDbChildren();
    }
}
