package com.intellij.diff.requests;

import com.intellij.openapi.util.UserDataHolderBase;

public abstract class DiffRequest extends UserDataHolderBase {
    public abstract String getTitle();
    public void onAssigned(boolean assigned) {
        com.intellij.util.concurrency.ThreadingAssertions.assertEventDispatchThread();
    }
    public java.util.List<com.intellij.openapi.vfs.VirtualFile> getFilesToRefresh() { return java.util.List.of(); }
}
