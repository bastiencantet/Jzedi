package com.intellij.openapi.vfs;

import com.intellij.openapi.editor.Document;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;

/** Per-key metadata. A cached computation must never retain an editor just to validate its stamp. */
public final class VirtualFileCachedValue<T> {
    private final T strong;
    private final SoftReference<T> soft;
    private final long fileStamp;
    private final long documentStamp;
    private final WeakReference<Document> document;

    public VirtualFileCachedValue(T data, boolean soft, long fileStamp, long documentStamp) {
        this(data, soft, fileStamp, documentStamp, null);
    }

    VirtualFileCachedValue(T data, boolean soft, long fileStamp, long documentStamp, Document document) {
        this.strong = soft ? null : data;
        this.soft = soft ? new SoftReference<>(data) : null;
        this.fileStamp = fileStamp;
        this.documentStamp = documentStamp;
        this.document = document == null ? null : new WeakReference<>(document);
    }

    public T getData$intellij_platform_core() { return soft == null ? strong : soft.get(); }
    public long getFileModificationStamp$intellij_platform_core() { return fileStamp; }
    public long getDocumentModificationStamp$intellij_platform_core() { return documentStamp; }

    boolean matches(long fileStamp, long documentStamp, Document current) {
        return this.fileStamp == fileStamp && this.documentStamp == documentStamp
            && (document == null ? current == null : current != null && document.get() == current);
    }
}
