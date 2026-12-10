package com.intellij.openapi.project;

public interface Project extends com.intellij.openapi.components.ComponentManagerEx {
    default <T> T getService(Class<T> type) {
        return com.intellij.openapi.application.ApplicationManager.projectService(type, this);
    }
    default com.intellij.util.messages.MessageBus getMessageBus() {
        return com.intellij.openapi.application.ApplicationManager.getApplication().getMessageBus();
    }
    String getName();
    // The host provides the display name only. No IntelliJ project file is attached.
    default String getProjectFilePath() { return null; }
    default String getBasePath() { return null; }
    default boolean isDefault() { return false; }
    default boolean isDisposed() { return false; }
}
