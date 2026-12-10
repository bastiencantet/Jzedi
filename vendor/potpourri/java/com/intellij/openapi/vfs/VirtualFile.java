package com.intellij.openapi.vfs;

import com.intellij.openapi.util.UserDataHolderBase;
import java.nio.file.Path;

/** Local path metadata only. Content is available through the editor document. */
public abstract class VirtualFile extends UserDataHolderBase {
    public abstract String getPath();
    public java.io.InputStream getInputStream() throws java.io.IOException {
        throw new java.io.IOException("No input stream for this virtual file");
    }
    public com.intellij.openapi.fileTypes.FileType getFileType() {
        return com.intellij.openapi.file.exclude.OverrideFileTypeManager.getInstance().resolve(this);
    }
    public String getName() { return toNioPath().getFileName().toString(); }
    public CharSequence getNameSequence() { return getName(); }
    public String getPresentableName() { return getName(); }
    public String getExtension() {
        String name = getName();
        int i = name.lastIndexOf('.');
        return i < 0 ? null : name.substring(i + 1);
    }
    public String getNameWithoutExtension() {
        String name = getName();
        int i = name.lastIndexOf('.');
        return i < 0 ? name : name.substring(0, i);
    }
    public Path toNioPath() { return Path.of(getPath()); }
    public String getUrl() { return "file://" + getPath(); }
    public String getPresentableUrl() { return getPath(); }
    public boolean isValid() { return true; }
    public boolean isWritable() { return false; }
    public boolean isDirectory() { return false; }
    public boolean isInLocalFileSystem() { return true; }
    @Override public String toString() { return getUrl(); }
}
