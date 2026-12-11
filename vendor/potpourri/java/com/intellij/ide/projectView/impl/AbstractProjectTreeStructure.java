package com.intellij.ide.projectView.impl;

import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.swing.tree.DefaultMutableTreeNode;

public abstract class AbstractProjectTreeStructure extends ProjectAbstractTreeStructureBase {
    private static final int CHILD_LIMIT = 1024;
    private static final int DEPTH_LIMIT = 32;
    private final FileNode root;

    public AbstractProjectTreeStructure(Project project) {
        String base = project.getBasePath();
        VirtualFile directory = base == null ? null : LocalFileSystem.getInstance().findFileByPath(base);
        root = new FileNode(project.getName(), null, null);
        if (directory != null && directory.isDirectory()) {
            Path projectRoot = directory.toNioPath();
            root.add(new FileNode(directory.getName(), projectRoot, projectRoot));
        }
    }

    @Override public Object getRootElement() { return root; }

    @Override public Object[] getChildElements(Object element) {
        if (!(element instanceof FileNode node)) return new Object[0];
        node.loadChildren();
        return java.util.Collections.list(node.children()).toArray();
    }

    @Override public boolean isLeaf(Object element) {
        return !(element instanceof FileNode node) || node.isLeaf();
    }

    @Override public Object getParentElement(Object element) {
        return element instanceof FileNode node ? node.getParent() : null;
    }

    private static final class FileNode extends DefaultMutableTreeNode {
        private final Path path;
        private final Path projectRoot;
        private boolean loaded;

        FileNode(String title, Path path, Path projectRoot) {
            super(new ProjectViewNode<Path>(path) {
                @Override public VirtualFile getVirtualFile() {
                    if (!withinProject(path, projectRoot)) return null;
                    return LocalFileSystem.getInstance().findFileByPath(path.toString());
                }
                @Override public String toString() { return title; }
            });
            this.path = path;
            this.projectRoot = projectRoot;
        }

        @Override public boolean isLeaf() {
            return path == null ? super.isLeaf() : !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
        }

        void loadChildren() {
            if (loaded) return;
            loaded = true;
            if (getLevel() >= DEPTH_LIMIT || !withinProject(path, projectRoot)
                    || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return;
            List<Path> paths = new ArrayList<>();
            try (var entries = Files.newDirectoryStream(path)) {
                for (Path child : entries) {
                    if (!Files.isSymbolicLink(child)) paths.add(child);
                    if (paths.size() >= CHILD_LIMIT) break;
                }
            } catch (IOException | java.nio.file.DirectoryIteratorException unavailable) {
                return;
            }
            paths.sort(Comparator.comparing(child -> child.getFileName().toString()));
            for (Path child : paths) add(new FileNode(child.getFileName().toString(), child, projectRoot));
        }
    }

    private static boolean withinProject(Path path, Path root) {
        if (path == null || root == null) return false;
        try {
            return path.toRealPath().startsWith(root.toRealPath());
        } catch (IOException unavailable) {
            return false;
        }
    }
}
