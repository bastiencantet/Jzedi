package com.intellij.platform.util.progress;

public interface ProgressReporter0 {
    ProgressReporter0 step(double size, String title);
    RawProgressReporter rawReporter();
}
