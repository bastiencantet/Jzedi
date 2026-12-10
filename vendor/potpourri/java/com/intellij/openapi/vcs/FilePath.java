package com.intellij.openapi.vcs;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Path;

public interface FilePath {
    VirtualFile getVirtualFile();
    VirtualFile getVirtualFileParent();
    File getIOFile();
    default Path getNioPath() { return getIOFile().toPath(); }
    String getName();
    String getPath();
    String getPresentableUrl();
    Charset getCharset();
    Charset getCharset(Project project);
    FileType getFileType();
    boolean isDirectory();
    boolean isNonLocal();
    boolean isUnder(FilePath parent, boolean strict);
    FilePath getParentPath();
}
