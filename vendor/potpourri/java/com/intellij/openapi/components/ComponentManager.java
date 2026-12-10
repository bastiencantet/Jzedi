package com.intellij.openapi.components;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.util.messages.MessageBus;

public interface ComponentManager {
    <T> T getService(Class<T> type);

    /** Returns an already initialized service, or null without creating one. */
    default <T> T getServiceIfCreated(Class<T> type) {
        return this instanceof Project project ? ApplicationManager.projectServiceIfCreated(type, project) : null;
    }

    MessageBus getMessageBus();
}
