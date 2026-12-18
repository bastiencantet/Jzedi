package com.intellij.ide;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

/** File trust checks for hosted code. Only the current window can supply a trusted root. */
public final class TrustedFiles {
    private TrustedFiles() {}

    public static boolean isTrusted(VirtualFile file, Project project) {
        return file != null && file.isValid() && file.isInLocalFileSystem()
                && com.intellij.ide.trustedProjects.TrustedProjects.isProjectTrusted(file.toNioPath(), project);
    }
}
