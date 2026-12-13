package com.intellij.openapi.diagnostic;

import java.util.Objects;

/** Diagnostic data remains in memory and separate from the exception message. */
public class RuntimeExceptionWithAttachments extends RuntimeException implements ExceptionWithAttachments {
    private final String userMessage;
    private final Attachment[] attachments;

    public RuntimeExceptionWithAttachments(String message, Attachment... attachments) {
        super(Objects.requireNonNull(message));
        this.userMessage = null;
        this.attachments = attachments.clone();
    }

    public RuntimeExceptionWithAttachments(Throwable cause, Attachment... attachments) {
        super(Objects.requireNonNull(cause));
        this.userMessage = null;
        this.attachments = attachments.clone();
    }

    public RuntimeExceptionWithAttachments(String message, Throwable cause, Attachment... attachments) {
        super(Objects.requireNonNull(message), cause);
        this.userMessage = null;
        this.attachments = attachments.clone();
    }

    public RuntimeExceptionWithAttachments(String userMessage, String message, Attachment... attachments) {
        super(Objects.requireNonNull(message));
        this.userMessage = Objects.requireNonNull(userMessage);
        this.attachments = attachments.clone();
    }

    public String getUserMessage() { return userMessage; }
    @Override public Attachment[] getAttachments() { return attachments.clone(); }
}
