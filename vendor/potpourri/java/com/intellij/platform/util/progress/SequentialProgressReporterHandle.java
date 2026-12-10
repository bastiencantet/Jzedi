package com.intellij.platform.util.progress;

public interface SequentialProgressReporterHandle extends AutoCloseable {
    SequentialProgressReporter getReporter();
    @Override void close();
}
