package com.intellij.openapi.roots;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public final class JavaProjectRootsUtil {
    private JavaProjectRootsUtil() {}

    public static boolean isInGeneratedCode(VirtualFile file, Project project) {
        // This content root has no declared generated-source roots.
        return false;
    }
}
