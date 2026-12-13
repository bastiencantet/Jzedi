package com.intellij.openapi.fileEditor.impl;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;

public final class FileDocumentManagerImpl {
    private static final Key<Document> DOCUMENT = Key.create("bridge.detached.document");
    private static final Key<VirtualFile> FILE = Key.create("bridge.detached.file");

    private FileDocumentManagerImpl() {}

    public static boolean isDetachedDocumentModified(Document document) {
        return registeredFile(document) instanceof LightVirtualFile file
                && !document.getText().contentEquals(file.getContent());
    }

    /** The caller owns persistence. Acknowledgment only updates the detached in-memory baseline. */
    public static final class SaveHandoff {
        private final LightVirtualFile file;
        private final Document document;
        private final String text;
        private final long stamp;
        private final long fileStamp;
        private boolean acknowledged;

        private SaveHandoff(LightVirtualFile file, Document document) {
            this.file = file;
            this.document = document;
            text = document.getText();
            stamp = document.getModificationStamp();
            fileStamp = file.getModificationStamp();
        }

        public String text() { return text; }

        public boolean acknowledge() {
            requireEdt();
            if (acknowledged || registeredFile(document) != file || registeredDocument(file) != document
                    || !file.isValid() || !file.isWritable() || !document.isWritable() || document.getModificationStamp() != stamp
                    || file.getModificationStamp() != fileStamp || !document.getText().equals(text)) return false;
            file.setContent(this, text, false);
            acknowledged = true;
            return true;
        }
    }

    public static SaveHandoff captureDetachedSave(VirtualFile expectedFile, Document document) {
        requireEdt();
        if (!(expectedFile instanceof LightVirtualFile file) || !file.isValid() || !file.isWritable()
                || registeredFile(document) != file || registeredDocument(file) != document || !document.isWritable())
            throw new IllegalArgumentException("Expected a writable document attached to this detached file");
        return new SaveHandoff(file, document);
    }

    private static void requireEdt() {
        if (!javax.swing.SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Detached save handoff requires the event dispatch thread");
    }

    public static void registerDocument(Document document, VirtualFile file) {
        unregisterDocument(file);
        var previous = document.getUserData(FILE);
        if (previous != null) unregisterDocument(previous);
        file.putUserData(DOCUMENT, document);
        document.putUserData(FILE, file);
    }

    public static Document registeredDocument(VirtualFile file) {
        return file == null ? null : file.getUserData(DOCUMENT);
    }

    public static VirtualFile registeredFile(Document document) {
        return document == null ? null : document.getUserData(FILE);
    }

    public static void unregisterDocument(VirtualFile file) {
        var document = registeredDocument(file);
        if (document == null) return;
        file.putUserData(DOCUMENT, null);
        document.putUserData(FILE, null);
    }
}
