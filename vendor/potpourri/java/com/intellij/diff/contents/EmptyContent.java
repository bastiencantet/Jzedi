package com.intellij.diff.contents;

import com.intellij.openapi.fileTypes.FileType;

public class EmptyContent extends DiffContentBase {
    @Override public FileType getContentType() { return null; }
}
