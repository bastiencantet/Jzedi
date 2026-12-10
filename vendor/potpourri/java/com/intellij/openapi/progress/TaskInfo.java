package com.intellij.openapi.progress;

public interface TaskInfo {
    String getTitle();
    String getCancelText();
    String getCancelTooltipText();
    boolean isCancellable();
}
