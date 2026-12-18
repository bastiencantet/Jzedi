package com.intellij.psi.search;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import potpourri.ActionFileAccess;
import potpourri.WindowPool;

/** A directory scope describes membership; it does not enumerate or authorize files. */
public final class GlobalSearchScopesCore {
    public static GlobalSearchScope directoryScope(PsiDirectory directory, boolean includeSubdirectories) {
        if (directory == null) throw new IllegalArgumentException("Expected a PSI directory");
        return directoryScope(directory.getProject(), directory.getVirtualFile(), includeSubdirectories);
    }

    public static GlobalSearchScope directoryScope(Project project, VirtualFile directory, boolean includeSubdirectories) {
        return directoriesScope(project, includeSubdirectories, directory);
    }

    public static GlobalSearchScope directoriesScope(Project project, boolean includeSubdirectories,
                                                      VirtualFile... directories) {
        if (project == null || directories == null)
            throw new IllegalArgumentException("Expected a project and virtual directories");
        if (directories.length == 0) return GlobalSearchScope.EMPTY_SCOPE;
        for (var directory : directories) {
            if (directory == null) throw new IllegalArgumentException("Expected a virtual directory");
        }
        return new DirectoryScope(project, Set.copyOf(List.of(directories)), includeSubdirectories);
    }

    public static final class DirectoryScope extends GlobalSearchScope {
        private final Set<VirtualFile> roots;
        private final boolean recursive;

        public DirectoryScope(Project project, VirtualFile directory, boolean recursive) {
            this(project, Set.of(directory), recursive);
        }

        private DirectoryScope(Project project, Set<VirtualFile> roots, boolean recursive) {
            super(project);
            this.roots = roots;
            this.recursive = recursive;
        }

        @Override public boolean contains(VirtualFile file) {
            if (file == null) throw new IllegalArgumentException("Expected a virtual file");
            if (!liveOwner()) return false;
            ProgressManager.checkCanceled();
            try {
                if (file.isInLocalFileSystem()) ActionFileAccess.checkLookup(file.toNioPath());
            } catch (IOException denied) {
                return false;
            }
            // Direct directories include themselves and their immediate entries.
            int limit = recursive ? 128 : 1;
            var current = file;
            for (int depth = 0; current != null && depth <= limit; depth++) {
                ProgressManager.checkCanceled();
                if (!current.isValid()) return false;
                if (current.isDirectory() && roots.contains(current)) return liveOwner();
                if (depth < limit) current = current.getParent();
            }
            return false;
        }

        private boolean liveOwner() {
            var owner = WindowPool.windowOwnerOf(WindowPool.pluginCallerLoader());
            return !getProject().isDisposed() && (owner == null || WindowPool.windowProjectOf(owner) == getProject());
        }

        @Override public boolean isSearchInModuleContent(Module module) {
            if (module == null) throw new IllegalArgumentException("Expected a module");
            return liveOwner() && !module.isDisposed() && module.getProject() == getProject();
        }

        @Override public boolean isSearchInLibraries() { return liveOwner(); }

        @Override public boolean equals(Object other) {
            return other instanceof DirectoryScope scope && getProject() == scope.getProject()
                    && recursive == scope.recursive && roots.equals(scope.roots);
        }

        @Override protected int calcHashCode() {
            return 31 * (31 * System.identityHashCode(getProject()) + roots.hashCode()) + (recursive ? 1 : 0);
        }
    }
}
