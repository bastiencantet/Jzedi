package com.intellij.diff.editor;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFileWithoutContent;
import com.intellij.testFramework.LightVirtualFile;
import java.io.IOException;
import java.io.InputStream;

public abstract class DiffVirtualFileBase extends LightVirtualFile
        implements DiffContentVirtualFile, VirtualFileWithoutContent {
    public static final Key<AnAction> ESCAPE_HANDLER = Key.create("ESCAPE_HANDLER");

    public DiffVirtualFileBase(String name) {
        super(name, DiffFileType.Companion.getINSTANCE(), "");
    }

    @Override public final boolean isWritable() { return false; }
    @Override public final void setWritable(boolean writable) {
        if (writable) throw new UnsupportedOperationException("A diff view is read-only");
    }

    @Override public final long getLength() { return 0; }
    @Override public final InputStream getInputStream() throws IOException {
        throw new IOException("A diff view has no file content");
    }

    @Override public final byte[] contentsToByteArray() throws IOException {
        throw new IOException("A diff view has no file content");
    }

    public AnAction createEscapeHandler() { return ESCAPE_HANDLER.get(this); }
}
