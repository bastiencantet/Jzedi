package com.intellij.openapi.fileTypes;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.vfs.VirtualFile;

public final class FileTypeManager {
    public static FileTypeManager getInstance() {
        return ApplicationManager.getApplication().getService(FileTypeManager.class);
    }

    public boolean isFileOfType(VirtualFile file, FileType type) {
        return file.getFileType() == type;
    }
}
