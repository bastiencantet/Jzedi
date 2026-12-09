package com.intellij.openapi.project;

public interface Project extends com.intellij.openapi.components.ComponentManager {
    default <T> T getService(Class<T> type) {
        return com.intellij.openapi.application.ApplicationManager.projectService(type, this);
    }
    default com.intellij.util.messages.MessageBus getMessageBus() {
        return com.intellij.openapi.application.ApplicationManager.getApplication().getMessageBus();
    }
    String getName();
    default boolean isDisposed() { return false; }
}
