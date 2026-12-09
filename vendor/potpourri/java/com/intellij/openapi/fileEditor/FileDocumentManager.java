package com.intellij.openapi.fileEditor;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.vfs.VirtualFile;

/** Each action runs in a fresh process with a single immutable editor snapshot. */
public abstract class FileDocumentManager {
    private static volatile FileDocumentManager instance;
    public static FileDocumentManager getInstance() {
        if (instance == null) throw new IllegalStateException("No editor snapshot is attached");
        return instance;
    }
    public static void attach(Document document, VirtualFile file) {
        instance = new FileDocumentManager() {
            public Document getDocument(VirtualFile key) { return key != null && key == file ? document : null; }
            public VirtualFile getFile(Document key) { return key == document ? file : null; }
        };
    }
    public abstract Document getDocument(VirtualFile file);
    public Document getCachedDocument(VirtualFile file) { return getDocument(file); }
    public abstract VirtualFile getFile(Document document);
}
