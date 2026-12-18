package com.intellij.openapi.roots;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashSet;
import java.util.function.Predicate;
import potpourri.ActionFileAccess;
import potpourri.WindowPool;

/** Shared file membership rules for the hosted project and its read scopes. */
public final class ProjectRootAccess {
    private ProjectRootAccess() {}

    public static boolean owns(Project project) {
        if (project == null || project.isDisposed()) return false;
        var worker = WindowPool.currentWindowProject();
        return worker == null || worker == project;
    }

    public static Path canonicalLocalPath(VirtualFile file) {
        if (file == null || !file.isInLocalFileSystem() || !file.isValid()) return null;
        try {
            var path = file.toNioPath().normalize();
            ActionFileAccess.checkLookup(path);
            return path.isAbsolute() && path.equals(path.toRealPath()) ? path : null;
        } catch (IOException | InvalidPathException | UnsupportedOperationException failure) {
            return null;
        }
    }

    public static VirtualFile workspaceRoot(Project project) {
        if (!owns(project) || project.getBasePath() == null) return null;
        try {
            var path = Path.of(project.getBasePath());
            if (!path.isAbsolute()) return null;
            var root = VirtualFileManager.getInstance().findFileByNioPath(path.toRealPath());
            return root != null && root.isDirectory() ? root : null;
        } catch (IOException | InvalidPathException failure) {
            return null;
        }
    }

    public static boolean contains(VirtualFile root, VirtualFile file) {
        if (root == null || file == null || !root.isValid() || !file.isValid() || root.getFileSystem() != file.getFileSystem())
            return false;
        if (root.isInLocalFileSystem()) {
            var directory = canonicalLocalPath(root);
            var candidate = canonicalLocalPath(file);
            return directory != null && candidate != null
                    && (candidate.equals(directory) || root.isDirectory() && candidate.startsWith(directory));
        }
        if (root.equals(file)) return true;
        if (!root.isDirectory()) return false;
        var visited = new HashSet<VirtualFile>();
        for (var parent = file.getParent(); parent != null && parent.isValid() && visited.add(parent); parent = parent.getParent())
            if (root.equals(parent)) return true;
        // A jar root may be an archive or an entry whose parent objects are not materialized.
        if (root.getFileSystem() == com.intellij.openapi.vfs.JarFileSystem.getInstance()) {
            String prefix = root.getPath();
            return file.getPath().startsWith(prefix.endsWith("/") ? prefix : prefix + "/");
        }
        return false;
    }

    public static boolean iterate(Collection<? extends VirtualFile> roots, ContentIterator visitor,
                                  com.intellij.openapi.vfs.VirtualFileFilter filter, Predicate<VirtualFile> included) {
        var pending = new ArrayDeque<VirtualFile>();
        var seen = new HashSet<VirtualFile>();
        for (var root : roots) if (root != null) pending.addLast(root);
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            var file = pending.removeFirst();
            if (!seen.add(file) || !included.test(file)) continue;
            if ((filter == null || filter.accept(file)) && !visitor.processFile(file)) return false;
            if (file.isDirectory()) {
                for (var child : file.getChildren()) pending.addLast(child);
            }
        }
        return true;
    }
}
