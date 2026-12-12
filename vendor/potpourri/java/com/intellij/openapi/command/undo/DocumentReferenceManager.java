package com.intellij.openapi.command.undo;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

public abstract class DocumentReferenceManager {
    private static final DocumentReferenceManager INSTANCE = new DocumentReferenceManager() {
        @Override public DocumentReference create(Document document) {
            Objects.requireNonNull(document);
            return new BoundDocument(document, FileDocumentManager.getInstance().getFile(document));
        }

        @Override public DocumentReference create(VirtualFile file) {
            return new BoundFile(Objects.requireNonNull(file));
        }
    };

    public static DocumentReferenceManager getInstance() { return INSTANCE; }
    public abstract DocumentReference create(Document document);
    public abstract DocumentReference create(VirtualFile file);

    private record BoundDocument(Document document, VirtualFile file) implements DocumentReference {
        @Override public Document getDocument() { return document; }
        @Override public VirtualFile getFile() { return file; }
    }

    private record BoundFile(VirtualFile file) implements DocumentReference {
        @Override public Document getDocument() { return FileDocumentManager.getInstance().getCachedDocument(file); }
        @Override public VirtualFile getFile() { return file; }
    }
}
