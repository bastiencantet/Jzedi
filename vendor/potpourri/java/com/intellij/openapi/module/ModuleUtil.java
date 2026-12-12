package com.intellij.openapi.module;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** Resolves files in the local content root supplied by the editor. */
public final class ModuleUtil {
    private ModuleUtil() {}

    public static Module findModuleForPsiElement(PsiElement element) {
        if (element == null || !element.isValid()) return null;
        var file = element.getContainingFile();
        return file == null ? null : findModuleForFile(file.getVirtualFile(), element.getProject());
    }

    public static Module findModuleForFile(VirtualFile file, Project project) {
        if (file == null || project == null || project.isDisposed() || project.getBasePath() == null) return null;
        try {
            Path root = Path.of(project.getBasePath()).toRealPath();
            Path path = file.toNioPath().normalize();
            if (!file.isValid() || !file.isInLocalFileSystem() || !path.isAbsolute()
                    || !path.startsWith(root) || !path.equals(path.toRealPath())) return null;
            return project.getService(ProjectContentModule.class);
        } catch (IOException | InvalidPathException | UnsupportedOperationException failure) {
            return null;
        }
    }

    private record ProjectContentModule(Project getProject) implements Module {
        public String getName() { return getProject.getName(); }
        public String getModuleFilePath() { return ""; }
        public VirtualFile getModuleFile() { return null; }
        public boolean isDisposed() { return getProject.isDisposed(); }
        public void dispose() {}
    }
}
