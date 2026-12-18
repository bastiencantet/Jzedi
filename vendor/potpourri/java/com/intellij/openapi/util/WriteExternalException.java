package com.intellij.openapi.util;

public final class WriteExternalException extends RuntimeException {
    public WriteExternalException(String message) { super(message); }
    public WriteExternalException(String message, Throwable cause) { super(message, cause); }
}
