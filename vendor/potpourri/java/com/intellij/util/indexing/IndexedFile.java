package com.intellij.util.indexing;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.VirtualFile;

public interface IndexedFile extends UserDataHolder {
    FileType getFileType();
    VirtualFile getFile();
    String getFileName();
    Project getProject();
}
