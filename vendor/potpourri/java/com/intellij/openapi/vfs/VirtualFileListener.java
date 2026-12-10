package com.intellij.openapi.vfs;

public interface VirtualFileListener extends java.util.EventListener {
    default void beforeContentsChange(VirtualFileEvent event) {}
    default void contentsChanged(VirtualFileEvent event) {}
    default void fileCreated(VirtualFileEvent event) {}
    default void beforeFileDeletion(VirtualFileEvent event) {}
    default void fileDeleted(VirtualFileEvent event) {}
    default void fileMoved(VirtualFileMoveEvent event) {}
    default void fileCopied(VirtualFileCopyEvent event) {}
    default void propertyChanged(VirtualFilePropertyEvent event) {}
}
