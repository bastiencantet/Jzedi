package com.intellij.openapi.fileEditor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

/** A worker can expose one editor snapshot, whose edits are returned to the host. */
public abstract class FileDocumentManager {
    private static SnapshotManager manager() {
        return ApplicationManager.getApplication().getService(SnapshotManager.class);
    }

    public static FileDocumentManager getInstance() { return manager(); }

    public static void attach(Document document, VirtualFile file) {
        manager().attachSnapshot(Objects.requireNonNull(document), file);
    }

    public static void detach(Document document) { manager().detachSnapshot(document); }

    public abstract Document getDocument(VirtualFile file);
    public Document getCachedDocument(VirtualFile file) { return getDocument(file); }
    public abstract VirtualFile getFile(Document document);
    public abstract Document[] getUnsavedDocuments();
    public abstract boolean isDocumentUnsaved(Document document);
    public abstract boolean isFileModified(VirtualFile file);
    public abstract void saveAllDocuments();
    public abstract void saveDocument(Document document);
    public abstract void saveDocumentAsIs(Document document);

    private record Snapshot(Document document, VirtualFile file, String originalText) {
        boolean isModified() { return !originalText.equals(document.getText()); }
    }

    private static final class SnapshotManager extends FileDocumentManager {
        private volatile Snapshot attached;

        synchronized void attachSnapshot(Document document, VirtualFile file) {
            var previous = attached;
            String originalText = previous != null && previous.document() == document
                    ? previous.originalText() : document.getText();
            attached = new Snapshot(document, file, originalText);
        }

        synchronized void detachSnapshot(Document document) {
            if (attached != null && attached.document() == document) attached = null;
        }

        @Override
        public Document getDocument(VirtualFile file) {
            var snapshot = attached;
            return snapshot != null && file != null && file == snapshot.file() ? snapshot.document() : FileDocumentManagerImpl.registeredDocument(file);
        }

        @Override
        public VirtualFile getFile(Document document) {
            var snapshot = attached;
            return snapshot != null && document == snapshot.document() ? snapshot.file() : FileDocumentManagerImpl.registeredFile(document);
        }

        @Override
        public Document[] getUnsavedDocuments() {
            var snapshot = attached;
            return snapshot != null && snapshot.isModified() ? new Document[]{snapshot.document()} : new Document[0];
        }

        @Override
        public boolean isDocumentUnsaved(Document document) {
            var snapshot = attached;
            return snapshot != null && document == snapshot.document()
                    ? snapshot.isModified() : FileDocumentManagerImpl.isDetachedDocumentModified(document);
        }

        @Override
        public boolean isFileModified(VirtualFile file) {
            var snapshot = attached;
            return snapshot != null && file != null && file == snapshot.file()
                    ? snapshot.isModified()
                    : FileDocumentManagerImpl.isDetachedDocumentModified(FileDocumentManagerImpl.registeredDocument(file));
        }

        @Override
        public void saveAllDocuments() {
            var snapshot = attached;
            if (snapshot != null) requireClean(snapshot);
        }

        @Override
        public void saveDocument(Document document) {
            var snapshot = attached;
            if (snapshot == null || document != snapshot.document()) {
                throw new IllegalArgumentException("Document is not attached to this worker");
            }
            requireClean(snapshot);
        }

        @Override
        public void saveDocumentAsIs(Document document) {
            saveDocument(document);
        }

        private void requireClean(Snapshot snapshot) {
            if (snapshot.isModified()) {
                throw new UnsupportedOperationException("Cannot save a modified editor snapshot to disk");
            }
        }
    }
}
