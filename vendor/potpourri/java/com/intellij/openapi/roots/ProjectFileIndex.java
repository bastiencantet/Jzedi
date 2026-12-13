package com.intellij.openapi.roots;

import com.intellij.openapi.module.ModuleUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.libraries.LibraryTablesRegistrar;
import com.intellij.openapi.vfs.JarFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public interface ProjectFileIndex extends FileIndex {
    static ProjectFileIndex getInstance(Project project) {
        return project.getService(LocalIndex.class);
    }

    boolean isInLibrary(VirtualFile file);
    boolean isInLibraryClasses(VirtualFile file);
    boolean isInLibrarySource(VirtualFile file);

    final class LocalIndex implements ProjectFileIndex {
        private final Project project;
        private LocalIndex(Project project) { this.project = project; }

        @Override public boolean isInContent(VirtualFile file) {
            return ModuleUtil.findModuleForFile(file, project) != null;
        }

        @Override public boolean isInSourceContent(VirtualFile file) {
            return isInContent(file) && !file.isDirectory();
        }

        @Override public boolean isInLibrary(VirtualFile file) {
            return isInLibraryClasses(file) || isInLibrarySource(file);
        }

        @Override public boolean isInLibraryClasses(VirtualFile file) {
            return underRoot(file, OrderRootType.CLASSES);
        }

        @Override public boolean isInLibrarySource(VirtualFile file) {
            return underRoot(file, OrderRootType.SOURCES);
        }

        private boolean underRoot(VirtualFile file, OrderRootType type) {
            if (project.isDisposed() || file == null || !file.isValid()) return false;
            var table = LibraryTablesRegistrar.getInstance().getLibraryTable(project);
            for (var library : table.getLibraries()) {
                for (VirtualFile root : library.getFiles(type)) {
                    if (contains(root, file)) return true;
                }
            }
            return false;
        }

        private static boolean contains(VirtualFile root, VirtualFile file) {
            if (!root.isValid() || root.getFileSystem() != file.getFileSystem()) return false;
            if (root.getFileSystem() == JarFileSystem.getInstance()) {
                String prefix = root.getPath();
                return prefix.equals(file.getPath()) || root.isDirectory()
                        && file.getPath().startsWith(prefix.endsWith("/") ? prefix : prefix + "/");
            }
            if (!file.isInLocalFileSystem() || !root.isInLocalFileSystem()) return false;
            try {
                Path path = file.toNioPath().normalize();
                Path parent = root.toNioPath().normalize();
                if (!path.isAbsolute() || !parent.isAbsolute() || !path.startsWith(parent)) return false;
                // A link under a library must not claim files from another checkout.
                return parent.equals(parent.toRealPath()) && path.equals(path.toRealPath());
            } catch (IOException | InvalidPathException | UnsupportedOperationException inaccessible) {
                return false;
            }
        }
    }
}
