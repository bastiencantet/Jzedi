package com.intellij.openapi.vcs.impl;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.messages.Topic;

public interface VcsBaseContentProviderListener {
    Topic<VcsBaseContentProviderListener> TOPIC = new Topic<>(VcsBaseContentProviderListener.class);
    void onFileBaseContentChanged(VirtualFile file);
}
