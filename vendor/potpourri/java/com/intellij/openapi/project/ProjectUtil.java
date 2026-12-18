package com.intellij.openapi.project;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

public final class ProjectUtil {
    private ProjectUtil() {}

    public static Module[] getModules(Project project) {
        return com.intellij.openapi.roots.ProjectRootAccess.owns(project)
                ? com.intellij.openapi.module.ModuleManager.getInstance(project).getModules() : Module.EMPTY_ARRAY;
    }

    public static VirtualFile guessProjectDir(Project project) {
        Objects.requireNonNull(project);
        if (project.isDefault() || project.isDisposed()) return null;

        VirtualFile firstDirectory = null;
        for (VirtualFile root : BaseProjectDirectories.getBaseDirectories(project)) {
            if (!root.isValid() || !root.isDirectory()) continue;
            if (root.getFileSystem() instanceof LocalFileSystem) return root;
            if (firstDirectory == null) firstDirectory = root;
        }
        return firstDirectory;
    }

    public static VirtualFile guessModuleDir(Module module) {
        VirtualFile[] roots = ModuleRootManager.getInstance(module).getContentRoots();
        return roots.length == 0 ? null : roots[0];
    }
}
