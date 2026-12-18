package com.intellij.diff.contents;

import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.pom.Navigatable;

public interface DiffContent extends UserDataHolder {
    FileType getContentType();
    default Navigatable getNavigatable() { return null; }
    default void onAssigned(boolean assigned) { com.intellij.util.concurrency.ThreadingAssertions.assertEventDispatchThread(); }
    default OpenFileDescriptor getOpenFileDescriptor() {
        return getNavigatable() instanceof OpenFileDescriptor descriptor ? descriptor : null;
    }
}
