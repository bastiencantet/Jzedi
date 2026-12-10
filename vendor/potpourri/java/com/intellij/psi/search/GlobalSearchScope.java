package com.intellij.psi.search;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

public abstract class GlobalSearchScope extends SearchScope {
    private final Project project;

    protected GlobalSearchScope() { this(null); }
    protected GlobalSearchScope(Project project) { this.project = project; }
    public Project getProject() { return project; }

    private static GlobalSearchScope matching(Project project, Predicate<VirtualFile> predicate) {
        return new GlobalSearchScope(project) {
            @Override public boolean contains(VirtualFile file) {
                return file != null && file.isValid() && predicate.test(file);
            }
        };
    }

    public static GlobalSearchScope projectScope(Project project) {
        String base = project.getBasePath();
        if (base == null) return matching(project, file -> false);
        Path root = Path.of(base).toAbsolutePath().normalize();
        return matching(project, file -> file.isInLocalFileSystem() && file.toNioPath().normalize().startsWith(root));
    }

    public static GlobalSearchScope fileScope(Project project, VirtualFile file) {
        return filesScope(project, List.of(file));
    }

    public static GlobalSearchScope filesScope(Project project, Collection<? extends VirtualFile> files) {
        var selected = Set.copyOf(files);
        return matching(project, selected::contains);
    }

    public static GlobalSearchScope getScopeRestrictedByFileTypes(GlobalSearchScope scope, FileType... types) {
        var allowed = Set.copyOf(List.of(types));
        return matching(scope.getProject(), file -> scope.contains(file) && allowed.contains(file.getFileType()));
    }

    public GlobalSearchScope intersectWith(GlobalSearchScope other) {
        return matching(commonProject(other), file -> contains(file) && other.contains(file));
    }

    public GlobalSearchScope uniteWith(GlobalSearchScope other) {
        return matching(commonProject(other), file -> contains(file) || other.contains(file));
    }

    private Project commonProject(GlobalSearchScope other) {
        if (project == null) return other.project;
        if (other.project != null && other.project != project)
            throw new IllegalArgumentException("Search scopes must belong to the same project");
        return project;
    }
}
