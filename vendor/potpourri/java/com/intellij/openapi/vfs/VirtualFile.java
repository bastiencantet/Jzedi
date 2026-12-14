package com.intellij.openapi.vfs;

import com.intellij.openapi.util.UserDataHolderBase;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Virtual file metadata. Local editor snapshots keep their content in the editor document. */
public abstract class VirtualFile extends UserDataHolderBase {
    public static final VirtualFile[] EMPTY_ARRAY = new VirtualFile[0];

    private volatile Charset charset = StandardCharsets.UTF_8;

    public abstract String getPath();

    public void refresh(boolean asynchronous, boolean recursive) {
        com.intellij.openapi.vfs.newvfs.RefreshQueue.getInstance().refresh(asynchronous, recursive, null,
                com.intellij.openapi.application.ModalityState.defaultModalityState(), java.util.List.of(this));
    }

    public InputStream getInputStream() throws IOException {
        throw new IOException("No input stream for this virtual file");
    }

    public OutputStream getOutputStream(Object requestor) throws IOException {
        return getOutputStream(requestor, -1, -1);
    }

    public OutputStream getOutputStream(Object requestor, long newModificationStamp, long newTimeStamp)
            throws IOException {
        throw new IOException("No output stream for this virtual file");
    }

    public byte[] contentsToByteArray() throws IOException {
        try (InputStream input = getInputStream()) {
            return input.readAllBytes();
        }
    }

    public Charset getCharset() { return charset; }
    public void setCharset(Charset charset) {
        this.charset = charset == null ? StandardCharsets.UTF_8 : charset;
    }

    public long getModificationStamp() { return 0; }
    public long getLength() { return 0; }
    public VirtualFile getParent() { return null; }
    public VirtualFile getCanonicalFile() { return this; }
    public boolean exists() { return isValid(); }
    public VirtualFile[] getChildren() { return EMPTY_ARRAY; }
    public VirtualFile findFileByRelativePath(String path) {
        if (path == null) throw new IllegalArgumentException("Expected a relative path");
        if (path.startsWith("/")) return null;
        com.intellij.openapi.progress.ProgressManager.checkCanceled();
        VirtualFile current = this;
        if (!canResolve(current)) return null;
        for (String segment : path.split("/")) {
            if (segment.isEmpty() || segment.equals(".")) continue;
            com.intellij.openapi.progress.ProgressManager.checkCanceled();
            current = segment.equals("..") ? current.getParent() : current.findChild(segment);
            if (!canResolve(current)) return null;
        }
        return current;
    }

    private static boolean canResolve(VirtualFile file) {
        if (file == null) return false;
        try {
            if (file.isInLocalFileSystem()) potpourri.ActionFileAccess.checkLookup(file.toNioPath());
            return file.isValid();
        } catch (IOException denied) {
            return false;
        }
    }

    public VirtualFile findChild(String name) {
        for (var child : getChildren()) {
            if (child.getName().equals(name)) return child;
        }
        return null;
    }

    public com.intellij.openapi.fileTypes.FileType getFileType() {
        var type = com.intellij.openapi.file.exclude.OverrideFileTypeManager.getInstance().resolve(this);
        return type == com.intellij.openapi.fileTypes.UnknownFileType.INSTANCE
                ? com.intellij.openapi.fileTypes.FileTypeManager.getInstance().getFileTypeByFileName(getName())
                : type;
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
    public void setWritable(boolean writable) throws IOException {
        throw new IOException("Changing writability is not supported");
    }
    public boolean isDirectory() { return false; }
    public boolean isInLocalFileSystem() { return true; }
    public VirtualFileSystem getFileSystem() {
        return isInLocalFileSystem() ? LocalFileSystem.getInstance() : VirtualFileSystem.inMemory();
    }
    @Override public String toString() { return getUrl(); }
}
