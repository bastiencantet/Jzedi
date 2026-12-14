package com.intellij.openapi.project;

import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import java.nio.file.InvalidPathException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public abstract class BaseProjectDirectories {
    public static final Companion Companion = new Companion();

    public BaseProjectDirectories(Project project) {
        Objects.requireNonNull(project);
    }

    public abstract boolean isProcessing();
    protected abstract Set<VirtualFile> getBaseDirectories();
    public abstract VirtualFile getBaseDirectoryFor(VirtualFile file);

    public final boolean contains(VirtualFile file) {
        return getBaseDirectoryFor(file) != null;
    }

    public static Set<VirtualFile> getBaseDirectories(Project project) {
        return Companion.getBaseDirectories(project);
    }

    public static BaseProjectDirectories getInstance(Project project) {
        return Companion.getInstance(project);
    }

    public static final class Companion {
        private Companion() {}

        public Set<VirtualFile> getBaseDirectories(Project project) {
            return getInstance(project).getBaseDirectories();
        }

        public BaseProjectDirectories getInstance(Project project) {
            return project.getService(WorkspaceDirectories.class);
        }
    }

    private static final class WorkspaceDirectories extends BaseProjectDirectories {
        private final Project project;

        private WorkspaceDirectories(Project project) {
            super(project);
            this.project = project;
        }

        @Override public boolean isProcessing() { return false; }

        @Override protected Set<VirtualFile> getBaseDirectories() {
            if (project.isDisposed()) return Set.of();
            return Collections.unmodifiableSet(new LinkedHashSet<>(
                    Arrays.asList(ProjectRootManager.getInstance(project).getContentRoots())));
        }

        @Override public VirtualFile getBaseDirectoryFor(VirtualFile file) {
            if (project.isDisposed() || file == null || !file.isValid() || !file.isInLocalFileSystem()) return null;
            var manager = ProjectRootManager.getInstance(project);
            if (!manager.getFileIndex().isInContent(file)) return null;
            try {
                var path = file.toNioPath().normalize();
                VirtualFile best = null;
                int depth = -1;
                for (var root : getBaseDirectories()) {
                    var prefix = root.toNioPath().normalize();
                    if (path.startsWith(prefix) && prefix.getNameCount() > depth) {
                        best = root;
                        depth = prefix.getNameCount();
                    }
                }
                return best;
            } catch (InvalidPathException | UnsupportedOperationException inaccessible) {
                return null;
            }
        }
    }
}
