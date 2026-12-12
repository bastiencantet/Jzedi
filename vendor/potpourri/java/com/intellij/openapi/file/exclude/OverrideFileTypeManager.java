package com.intellij.openapi.file.exclude;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.concurrent.ConcurrentHashMap;

public final class OverrideFileTypeManager {
    private final ConcurrentHashMap<String, FileType> types = new ConcurrentHashMap<>();

    public static OverrideFileTypeManager getInstance() {
        return ApplicationManager.getApplication().getService(OverrideFileTypeManager.class);
    }

    public boolean addFile(VirtualFile file, FileType type) {
        if (file.isDirectory() || !file.isValid()) return false;
        return types.put(file.getUrl(), type) != type;
    }

    public boolean removeFile(VirtualFile file) { return types.remove(file.getUrl()) != null; }
    public String getFileValue(VirtualFile file) {
        FileType override = types.get(file.getUrl());
        return override == null ? null : override.getName();
    }

    public boolean isMarkedPlainText(VirtualFile file) {
        return PlainTextFileType.INSTANCE.getName().equals(getFileValue(file));
    }

    public FileType resolve(VirtualFile file) { return types.getOrDefault(file.getUrl(), UnknownFileType.INSTANCE); }
}
