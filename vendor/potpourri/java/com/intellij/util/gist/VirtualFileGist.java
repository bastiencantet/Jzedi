package com.intellij.util.gist;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.function.Supplier;

public interface VirtualFileGist<Data> {
    Data getFileData(Project project, VirtualFile file);
    Supplier<Data> getUpToDateOrNull(Project project, VirtualFile file);

    @FunctionalInterface
    interface GistCalculator<Data> {
        Data calcData(Project project, VirtualFile file);
    }
}
