package com.intellij.openapi.vfs;

/** Persistent identifiers are supplied only by file systems that own an index. */
public interface VirtualFileWithId {
    int getId();
}
