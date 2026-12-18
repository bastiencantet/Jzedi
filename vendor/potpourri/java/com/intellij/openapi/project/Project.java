package com.intellij.openapi.project;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.util.UserDataHolderEx;

public interface Project extends com.intellij.openapi.components.ComponentManagerEx, com.intellij.openapi.extensions.AreaInstance, UserDataHolderEx {
    String DIRECTORY_STORE_FOLDER = ".idea";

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
    default VirtualFile getBaseDir() {
        var path = getBasePath();
        if (path == null || isDisposed()) return null;
        var file = LocalFileSystem.getInstance().findFileByPath(path);
        return file != null && file.isDirectory() ? file : null;
    }

    default VirtualFile getProjectFile() {
        var path = getProjectFilePath();
        return path == null || isDisposed() ? null : LocalFileSystem.getInstance().findFileByPath(path);
    }

    default String getPresentableUrl() {
        var path = getBasePath();
        return path == null ? getProjectFilePath() : path;
    }

    default String getLocationHash() {
        var path = getPresentableUrl();
        return Integer.toHexString((path == null ? getName() : FileUtil.toCanonicalPath(path)).hashCode());
    }

    default void save() { ApplicationManager.saveProjectSettings(this); }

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
