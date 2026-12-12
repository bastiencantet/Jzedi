package com.intellij.openapi.fileTypes;

import com.intellij.openapi.vfs.VirtualFile;
import javax.swing.Icon;

public interface FileType {
    String getName();
    String getDescription();
    String getDefaultExtension();
    Icon getIcon();
    boolean isBinary();
    /** Returns the language's explicit encoding, or null to leave detection to the host. */
    default String getCharset(VirtualFile file, byte[] content) { return null; }

    default boolean isReadOnly() { return false; }
}
