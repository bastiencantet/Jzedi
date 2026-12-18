package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileFilter;

public interface FileIndex {
    default boolean iterateContent(ContentIterator iterator) { return iterateContent(iterator, null); }
    boolean iterateContent(ContentIterator iterator, VirtualFileFilter filter);
    default boolean iterateContentUnderDirectory(VirtualFile directory, ContentIterator iterator) {
        return iterateContentUnderDirectory(directory, iterator, null);
    }
    boolean iterateContentUnderDirectory(VirtualFile directory, ContentIterator iterator, VirtualFileFilter filter);
    boolean isInContent(VirtualFile file);
    boolean isInSourceContent(VirtualFile file);
    boolean isInTestSourceContent(VirtualFile file);
}
