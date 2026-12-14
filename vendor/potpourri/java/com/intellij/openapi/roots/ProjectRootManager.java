package com.intellij.openapi.roots;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.libraries.LibraryTablesRegistrar;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public class ProjectRootManager implements ModificationTracker {
    private final Project project;

    protected ProjectRootManager(Project project) { this.project = project; }

    public static ProjectRootManager getInstance(Project project) {
        return project.getService(ProjectRootManager.class);
    }

    public ProjectFileIndex getFileIndex() {
        return ProjectFileIndex.getInstance(project);
    }

    public VirtualFile[] getContentRoots() {
        if (project.isDisposed() || project.getBasePath() == null) return VirtualFile.EMPTY_ARRAY;
        try {
            Path path = Path.of(project.getBasePath());
            if (!path.isAbsolute()) return VirtualFile.EMPTY_ARRAY;
            var root = VirtualFileManager.getInstance().findFileByNioPath(path.toRealPath());
            if (root != null && root.isDirectory() && getFileIndex().isInContent(root))
                return new VirtualFile[]{root};
        } catch (IOException | InvalidPathException inaccessible) {
            // A removed workspace must not fall back to the process directory.
        }
        return VirtualFile.EMPTY_ARRAY;
    }

    /** The hosted project supplies a content directory and has no configured module source roots. */
    public VirtualFile[] getContentSourceRoots() {
        return VirtualFile.EMPTY_ARRAY;
    }

    @Override public long getModificationCount() {
        return LibraryTablesRegistrar.getInstance().getModificationCount(project);
    }
}
