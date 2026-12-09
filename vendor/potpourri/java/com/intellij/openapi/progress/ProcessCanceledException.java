package com.intellij.openapi.progress;

public class ProcessCanceledException extends java.util.concurrent.CancellationException {
    public ProcessCanceledException() {}
    public ProcessCanceledException(Throwable cause) { initCause(cause); }
}
