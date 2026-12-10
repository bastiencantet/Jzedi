package com.intellij.testFramework;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent;
import com.intellij.util.LocalTimeCounter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Objects;

/** A writable text file whose content is held in memory. */
public class LightVirtualFile extends LightVirtualFileBase {
    private record Content(String text, long stamp) {}

    private volatile Content content;

    public LightVirtualFile() {
        this("");
    }

    public LightVirtualFile(String name) {
        this(name, "");
    }

    public LightVirtualFile(String name, CharSequence content) {
        this(name, null, content);
    }

    public LightVirtualFile(String name, FileType type, CharSequence content) {
        this(name, type, content, LocalTimeCounter.currentTime());
    }

    public LightVirtualFile(String name, FileType type, CharSequence content, long modificationStamp) {
        this(name, type, content, null, modificationStamp);
    }

    public LightVirtualFile(VirtualFile original, CharSequence content, long modificationStamp) {
        this(original.getName(), original.getFileType(), content, original.getCharset(), modificationStamp);
        setOriginalFile(original);
    }

    public LightVirtualFile(String name, FileType type, CharSequence content, Charset charset, long modificationStamp) {
        super(Objects.requireNonNull(name), type, modificationStamp);
        this.content = new Content(content.toString(), modificationStamp);
        setCharset(charset);
    }

    public CharSequence getContent() {
        return content.text();
    }

    @Override
    public long getModificationStamp() {
        return content.stamp();
    }

    @Override
    public synchronized void setWritable(boolean writable) {
        super.setWritable(writable);
    }

    public synchronized void setContent(Object requestor, CharSequence text, boolean fireEvent) {
        if (!isWritable()) throw new IllegalStateException("File is read-only: " + getPath());
        String replacement = text.toString();
        if (replacement.equals(content.text())) return;
        long stamp = nextStamp();
        if (!fireEvent) {
            content = new Content(replacement, stamp);
            return;
        }
        var changes = ApplicationManager.getApplication().getMessageBus()
                .syncPublisher(VirtualFileManager.VFS_CHANGES);
        var events = List.of(new VFileContentChangeEvent(requestor, this, content.stamp(), stamp));
        changes.before(events);
        content = new Content(replacement, stamp);
        changes.after(events);
    }

    @Override
    public byte[] contentsToByteArray() throws IOException {
        return encodedContent();
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return new ByteArrayInputStream(encodedContent());
    }

    @Override
    public long getLength() {
        return encodedContent().length;
    }

    private byte[] encodedContent() {
        return getContent().toString().getBytes(getCharset());
    }

    @Override
    public synchronized OutputStream getOutputStream(Object requestor, long newModificationStamp, long newTimeStamp)
            throws IOException {
        requireWritable();
        Charset charset = getCharset();
        return new OutputStream() {
            private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            private boolean closed;

            @Override
            public void write(int value) throws IOException {
                requireOpen();
                bytes.write(value);
            }

            @Override
            public void write(byte[] buffer, int offset, int length) throws IOException {
                requireOpen();
                bytes.write(buffer, offset, length);
            }

            @Override
            public void close() throws IOException {
                if (closed) return;
                closed = true;
                replaceFromStream(bytes.toString(charset), newModificationStamp);
            }

            private void requireOpen() throws IOException {
                if (closed) throw new IOException("Stream is closed");
            }
        };
    }

    private synchronized void replaceFromStream(String text, long stamp) throws IOException {
        requireWritable();
        content = new Content(text, stamp == -1 ? nextStamp() : stamp);
    }

    private long nextStamp() {
        long stamp = LocalTimeCounter.currentTime();
        return stamp == content.stamp() ? LocalTimeCounter.currentTime() : stamp;
    }

    private void requireWritable() throws IOException {
        if (!isWritable()) throw new IOException("File is read-only: " + getPath());
    }
}
