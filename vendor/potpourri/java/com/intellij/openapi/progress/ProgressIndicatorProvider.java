package com.intellij.openapi.progress;

public abstract class ProgressIndicatorProvider {
    public static ProgressIndicator getGlobalProgressIndicator() {
        return ProgressManager.getInstance().getProgressIndicator();
    }
}
