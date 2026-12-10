package com.intellij.openapi.progress;

public interface PerformInBackgroundOption {
    PerformInBackgroundOption ALWAYS_BACKGROUND = new PerformInBackgroundOption() {
        @Override public boolean shouldStartInBackground() { return true; }
        @Override public void processSentToBackground() {}
    };

    boolean shouldStartInBackground();
    void processSentToBackground();
}
