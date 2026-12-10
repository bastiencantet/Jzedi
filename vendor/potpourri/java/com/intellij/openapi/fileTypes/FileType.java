package com.intellij.openapi.fileTypes;

import javax.swing.Icon;

public interface FileType {
    String getName();
    String getDescription();
    String getDefaultExtension();
    Icon getIcon();
    boolean isBinary();
    default boolean isReadOnly() { return false; }
}
