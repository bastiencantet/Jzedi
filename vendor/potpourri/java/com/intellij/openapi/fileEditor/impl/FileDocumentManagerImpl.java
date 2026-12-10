package com.intellij.openapi.fileEditor.impl;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;

public final class FileDocumentManagerImpl {
    private static final Key<Document> DOCUMENT = Key.create("bridge.detached.document");
    private static final Key<VirtualFile> FILE = Key.create("bridge.detached.file");

    private FileDocumentManagerImpl() {}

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
