package com.intellij.openapi.vfs.impl;

import com.intellij.openapi.vfs.VirtualFileEvent;
import com.intellij.openapi.vfs.VirtualFileListener;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent;
import java.util.List;

public class BulkVirtualFileListenerAdapter implements BulkFileListener {
    private final VirtualFileListener listener;
    private final com.intellij.openapi.vfs.VirtualFileSystem fileSystem;

    public BulkVirtualFileListenerAdapter(VirtualFileListener listener) { this(listener, null); }
    public BulkVirtualFileListenerAdapter(VirtualFileListener listener, com.intellij.openapi.vfs.VirtualFileSystem fileSystem) {
        this.listener = java.util.Objects.requireNonNull(listener);
        this.fileSystem = fileSystem;
    }

    @Override public void before(List<? extends VFileEvent> events) {
        for (var event : events) {
            if (event instanceof VFileContentChangeEvent change
                    && (fileSystem == null || change.getFile().getFileSystem() == fileSystem))
                listener.beforeContentsChange(new VirtualFileEvent(change.getRequestor(), change.getFile()));
        }
    }

    @Override public void after(List<? extends VFileEvent> events) {
        for (var event : events) {
            if (event instanceof VFileContentChangeEvent change
                    && (fileSystem == null || change.getFile().getFileSystem() == fileSystem))
                listener.contentsChanged(new VirtualFileEvent(change.getRequestor(), change.getFile()));
        }
    }
}
