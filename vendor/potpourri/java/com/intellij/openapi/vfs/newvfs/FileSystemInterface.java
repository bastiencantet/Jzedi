package com.intellij.openapi.vfs.newvfs;

import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Objects;

public interface FileSystemInterface {
    long DEFAULT_LENGTH = 0L;
    long DEFAULT_TIMESTAMP = 0L;

    boolean exists(VirtualFile file);
    String[] list(VirtualFile file);
    boolean isDirectory(VirtualFile file);
    long getTimeStamp(VirtualFile file);
    void setTimeStamp(VirtualFile file, long timestamp) throws IOException;
    boolean isWritable(VirtualFile file);
    void setWritable(VirtualFile file, boolean writable) throws IOException;
    boolean isSymLink(VirtualFile file);
    String resolveSymLink(VirtualFile file);

    default Iterable<VirtualFile> findCachedFilesForPath(String path) {
        Objects.requireNonNull(path);
        return List.of();
    }

    default VirtualFile findFileByPathWithoutCaching(String path) {
        Objects.requireNonNull(path);
        throw new UnsupportedOperationException("Uncached lookup requires a file system provider");
    }

    VirtualFile createChildDirectory(Object requestor, VirtualFile parent, String name) throws IOException;
    VirtualFile createChildFile(Object requestor, VirtualFile parent, String name) throws IOException;
    void deleteFile(Object requestor, VirtualFile file) throws IOException;
    void moveFile(Object requestor, VirtualFile file, VirtualFile parent) throws IOException;
    void renameFile(Object requestor, VirtualFile file, String name) throws IOException;
    VirtualFile copyFile(Object requestor, VirtualFile file, VirtualFile parent, String name) throws IOException;
    byte[] contentsToByteArray(VirtualFile file) throws IOException;
    InputStream getInputStream(VirtualFile file) throws IOException;
    OutputStream getOutputStream(VirtualFile file, Object requestor, long modificationStamp, long timestamp)
            throws IOException;
    long getLength(VirtualFile file);
}
