package com.intellij.platform.util.progress;

public interface RawProgressReporterHandle extends AutoCloseable {
    RawProgressReporter getReporter();
    @Override void close();
}
