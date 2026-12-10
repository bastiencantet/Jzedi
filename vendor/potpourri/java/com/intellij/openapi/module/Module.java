package com.intellij.openapi.module;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public interface Module extends Disposable {
    String getName();
    Project getProject();
    String getModuleFilePath();
    VirtualFile getModuleFile();
    boolean isDisposed();
}
