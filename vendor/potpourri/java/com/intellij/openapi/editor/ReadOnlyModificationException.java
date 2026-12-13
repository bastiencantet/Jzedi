package com.intellij.openapi.editor;

public final class ReadOnlyModificationException extends RuntimeException {
    private final Document document;

    public ReadOnlyModificationException(Document document, String message) {
        super(message);
        this.document = java.util.Objects.requireNonNull(document);
    }

    public Document getDocument() { return document; }
}
