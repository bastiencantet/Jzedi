package com.intellij.openapi.project;

public final class IndexNotReadyException extends RuntimeException {
    private IndexNotReadyException(String message) { super(message); }

    public static IndexNotReadyException create() {
        return create("The project index is unavailable");
    }

    public static IndexNotReadyException create(String message) {
        return new IndexNotReadyException(message);
    }
}
