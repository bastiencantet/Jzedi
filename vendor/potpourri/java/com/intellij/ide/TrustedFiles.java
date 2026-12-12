package com.intellij.ide;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

/** File trust checks for hosted code. The bridge receives no authoritative trust decision. */
public final class TrustedFiles {
    private TrustedFiles() {}

    public static boolean isTrusted(VirtualFile file, Project project) {
        return false;
    }
}
