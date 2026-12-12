package com.intellij.openapi.roots;

import com.intellij.openapi.module.ModuleUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public interface ProjectFileIndex {
    static ProjectFileIndex getInstance(Project project) {
        return project.getService(LocalIndex.class);
    }

    boolean isInSourceContent(VirtualFile file);

    final class LocalIndex implements ProjectFileIndex {
        private final Project project;
        private LocalIndex(Project project) { this.project = project; }

        public boolean isInSourceContent(VirtualFile file) {
            return ModuleUtil.findModuleForFile(file, project) != null && !file.isDirectory();
        }
    }
}
