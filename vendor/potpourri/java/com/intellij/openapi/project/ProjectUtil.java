package com.intellij.openapi.project;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VirtualFile;

public final class ProjectUtil {
    private ProjectUtil() {}

    public static VirtualFile guessModuleDir(Module module) {
        VirtualFile[] roots = ModuleRootManager.getInstance(module).getContentRoots();
        return roots.length == 0 ? null : roots[0];
    }
}
