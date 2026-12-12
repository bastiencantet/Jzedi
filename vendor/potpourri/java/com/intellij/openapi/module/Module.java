package com.intellij.openapi.module;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public interface Module extends Disposable {
    default <T> T getService(Class<T> type) { return ApplicationManager.moduleService(type, this); }
    default String getExternalProjectPath() { return null; }
    String getName();
    Project getProject();
    String getModuleFilePath();
    VirtualFile getModuleFile();
    boolean isDisposed();
}
