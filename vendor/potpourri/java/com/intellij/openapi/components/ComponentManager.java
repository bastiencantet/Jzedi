package com.intellij.openapi.components;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.util.messages.MessageBus;

public interface ComponentManager extends Disposable, com.intellij.openapi.extensions.AreaInstance {
    @Override default void dispose() {}

    <T> T getService(Class<T> type);

    default boolean isDisposed() { return false; }
    default com.intellij.openapi.util.Condition<?> getDisposed() { return ignored -> isDisposed(); }

    /** Returns an already initialized service, or null without creating one. */
    default <T> T getServiceIfCreated(Class<T> type) {
        return this instanceof Project project ? ApplicationManager.projectServiceIfCreated(type, project) : null;
    }

    MessageBus getMessageBus();
}
