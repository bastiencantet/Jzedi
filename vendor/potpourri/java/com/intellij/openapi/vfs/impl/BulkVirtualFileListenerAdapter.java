package com.intellij.openapi.vfs.impl;

import com.intellij.openapi.vfs.VirtualFileEvent;
import com.intellij.openapi.vfs.VirtualFileListener;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent;
import java.util.List;

public final class BulkVirtualFileListenerAdapter implements BulkFileListener {
    private final VirtualFileListener listener;
    public BulkVirtualFileListenerAdapter(VirtualFileListener listener) { this.listener = listener; }

    @Override public void before(List<? extends VFileEvent> events) {
        for (var event : events) {
            if (event instanceof VFileContentChangeEvent change)
                listener.beforeContentsChange(new VirtualFileEvent(change.getRequestor(), change.getFile()));
        }
    }

    @Override public void after(List<? extends VFileEvent> events) {
        for (var event : events) {
            if (event instanceof VFileContentChangeEvent change)
                listener.contentsChanged(new VirtualFileEvent(change.getRequestor(), change.getFile()));
        }
    }
}
