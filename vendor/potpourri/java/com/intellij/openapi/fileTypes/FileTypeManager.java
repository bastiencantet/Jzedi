package com.intellij.openapi.fileTypes;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.vfs.VirtualFile;

public final class FileTypeManager {
    public static FileTypeManager getInstance() {
        return ApplicationManager.getApplication().getService(FileTypeManager.class);
    }

    public FileType getFileTypeByFileName(String name) {
        return switch (com.intellij.lang.Language.forFileName(name).getID()) {
            case "JAVA" -> com.intellij.ide.highlighter.JavaFileType.INSTANCE;
            case "JSON" -> com.intellij.json.JsonFileType.INSTANCE;
            case "yaml" -> org.jetbrains.yaml.YAMLFileType.YML;
            default -> UnknownFileType.INSTANCE;
        };
    }

    public boolean isFileOfType(VirtualFile file, FileType type) {
        return file.getFileType() == type;
    }
}
