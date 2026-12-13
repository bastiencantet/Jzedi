package com.intellij.openapi.fileTypes;

import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

public abstract class FileTypeRegistry {
    public static FileTypeRegistry getInstance() { return FileTypeManager.getInstance(); }

    public FileType getFileTypeByFile(VirtualFile file) { return file.getFileType(); }
    public boolean isFileOfType(VirtualFile file, FileType type) { return getFileTypeByFile(file) == type; }
    public FileType getFileTypeByFileName(CharSequence name) { return getFileTypeByFileName(name.toString()); }
    public abstract FileType getFileTypeByFileName(String name);
    public LanguageFileType findFileTypeByLanguage(com.intellij.lang.Language language) { return null; }

    public FileType getFileTypeByExtension(String extension) {
        Objects.requireNonNull(extension);
        return extension.isEmpty() ? UnknownFileType.INSTANCE : getFileTypeByFileName("file." + extension);
    }
}
