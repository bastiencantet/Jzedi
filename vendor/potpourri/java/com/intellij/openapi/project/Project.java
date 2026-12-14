package com.intellij.openapi.project;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolderEx;

public interface Project extends com.intellij.openapi.components.ComponentManagerEx, com.intellij.openapi.extensions.AreaInstance, UserDataHolderEx {
    default <T> T getUserData(Key<T> key) {
        return ApplicationManager.projectData(this).getUserData(key);
    }
    default <T> void putUserData(Key<T> key, T value) {
        ApplicationManager.projectData(this).putUserData(key, value);
    }
    default <T> T putUserDataIfAbsent(Key<T> key, T value) {
        return ApplicationManager.projectData(this).putUserDataIfAbsent(key, value);
    }
    default <T> boolean replace(Key<T> key, T previous, T value) {
        return ApplicationManager.projectData(this).replace(key, previous, value);
    }

    default <T> T getService(Class<T> type) {
        return com.intellij.openapi.application.ApplicationManager.projectService(type, this);
    }
    default com.intellij.util.messages.MessageBus getMessageBus() {
        return ApplicationManager.projectBus(this);
    }
    String getName();
    // A project may have a local root without an IntelliJ project file.
    default String getProjectFilePath() { return null; }
    default String getBasePath() { return null; }
    default boolean isDefault() { return false; }
    default boolean isDisposed() { return false; }

    default boolean isOpen() {
        if (isDisposed()) return false;
        var projects = ProjectManager.getInstanceIfCreated();
        return projects != null && projects.isOpen(this);
    }

    default boolean isInitialized() {
        if (isDisposed()) return false;
        var projects = ProjectManager.getInstanceIfCreated();
        return projects != null && projects.isInitialized(this);
    }
}
