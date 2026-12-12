package com.intellij.execution;

import com.intellij.openapi.diagnostic.Attachment;
import com.intellij.openapi.diagnostic.ExceptionWithAttachments;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

public abstract class ExecutionExceptionWithAttachments extends ExecutionException implements ExceptionWithAttachments {
    private final String stdout;
    private final String stderr;

    public ExecutionExceptionWithAttachments(String message, String stdout, String stderr) {
        this(message, null, stdout, stderr);
    }

    public ExecutionExceptionWithAttachments(String message, Throwable cause, String stdout, String stderr) {
        super(message, cause);
        this.stdout = stdout == null ? "" : stdout;
        this.stderr = stderr == null ? "" : stderr;
    }

    public ExecutionExceptionWithAttachments(String message, byte[] stdout, byte[] stderr) {
        this(message, null, decode(stdout), decode(stderr));
    }

    public ExecutionExceptionWithAttachments(String message, Throwable cause, byte[] stdout, byte[] stderr) {
        this(message, cause, decode(stdout), decode(stderr));
    }

    public final String getStdout() { return stdout; }
    public final String getStderr() { return stderr; }

    @Override public Attachment[] getAttachments() {
        var attachments = new ArrayList<Attachment>(2);
        if (!stdout.isBlank()) attachments.add(new Attachment("stdout.txt", stdout));
        if (!stderr.isBlank()) attachments.add(new Attachment("stderr.txt", stderr));
        return attachments.toArray(Attachment[]::new);
    }

    private static String decode(byte[] bytes) {
        return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
    }
}
