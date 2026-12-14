package com.intellij.psi.search;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

public abstract class GlobalSearchScope extends SearchScope {
    public static final GlobalSearchScope EMPTY_SCOPE = new GlobalSearchScope() {
        @Override public boolean contains(VirtualFile file) { return false; }
        @Override public boolean isSearchInModuleContent(Module module) { return false; }
        @Override public boolean isSearchInLibraries() { return false; }
        @Override public String toString() { return "EMPTY"; }
    };

    private final Project project;

    protected GlobalSearchScope() { this(null); }
    protected GlobalSearchScope(Project project) { this.project = project; }
    public Project getProject() { return project; }
    public final boolean accept(VirtualFile file) { return contains(file); }
    public int compare(VirtualFile first, VirtualFile second) { return 0; }
    public abstract boolean isSearchInModuleContent(Module module);
    public boolean isSearchInModuleContent(Module module, boolean testSources) {
        return isSearchInModuleContent(module);
    }
    public abstract boolean isSearchInLibraries();

    private static GlobalSearchScope matching(Project project, Predicate<VirtualFile> predicate) {
        return new GlobalSearchScope(project) {
            @Override public boolean contains(VirtualFile file) {
                return file != null && file.isValid() && predicate.test(file);
            }
            @Override public boolean isSearchInModuleContent(Module module) {
                return project != null && !module.isDisposed() && module.getProject() == project;
            }
            @Override public boolean isSearchInLibraries() { return false; }
        };
    }

    public static GlobalSearchScope projectScope(Project project) {
        String base = project.getBasePath();
        if (base == null) return matching(project, file -> false);
        Path root = Path.of(base).toAbsolutePath().normalize();
        return matching(project, file -> file.isInLocalFileSystem() && file.toNioPath().normalize().startsWith(root));
    }

    public static GlobalSearchScope allScope(Project project) {
        var content = projectScope(project);
        return new GlobalSearchScope(project) {
            @Override public boolean contains(VirtualFile file) {
                return !project.isDisposed() && (content.contains(file)
                        || com.intellij.openapi.roots.ProjectFileIndex.getInstance(project).isInLibrary(file));
            }
            @Override public boolean isSearchInModuleContent(Module module) {
                return !project.isDisposed() && content.isSearchInModuleContent(module);
            }
            @Override public boolean isSearchInLibraries() { return !project.isDisposed(); }
        };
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
        return new DelegatingGlobalSearchScope(scope, allowed) {
            @Override public boolean contains(VirtualFile file) {
                return super.contains(file) && allowed.contains(file.getFileType());
            }
        };
    }

    @Override public SearchScope intersectWith(SearchScope other) {
        return other instanceof GlobalSearchScope global ? intersectWith(global) : other.intersectWith(this);
    }

    @Override public GlobalSearchScope union(SearchScope other) {
        Objects.requireNonNull(other);
        if (other instanceof GlobalSearchScope global) return uniteWith(global);
        throw new UnsupportedOperationException("The bridge can only unite global search scopes");
    }

    public GlobalSearchScope intersectWith(GlobalSearchScope other) {
        return combine(other, false);
    }

    public GlobalSearchScope uniteWith(GlobalSearchScope other) {
        return combine(other, true);
    }

    private GlobalSearchScope combine(GlobalSearchScope other, boolean union) {
        Objects.requireNonNull(other);
        if (this == EMPTY_SCOPE) return union ? other : this;
        if (other == EMPTY_SCOPE) return union ? this : other;
        var first = this;
        return new GlobalSearchScope(commonProject(other)) {
            @Override public boolean contains(VirtualFile file) {
                boolean included = first.contains(file);
                return included == union ? included : other.contains(file);
            }
            @Override public boolean isSearchInModuleContent(Module module) {
                boolean included = first.isSearchInModuleContent(module);
                return included == union ? included : other.isSearchInModuleContent(module);
            }
            @Override public boolean isSearchInModuleContent(Module module, boolean testSources) {
                boolean included = first.isSearchInModuleContent(module, testSources);
                return included == union ? included : other.isSearchInModuleContent(module, testSources);
            }
            @Override public boolean isSearchInLibraries() {
                boolean included = first.isSearchInLibraries();
                return included == union ? included : other.isSearchInLibraries();
            }
        };
    }

    private Project commonProject(GlobalSearchScope other) {
        if (project == null) return other.project;
        if (other.project != null && other.project != project)
            throw new IllegalArgumentException("Search scopes must belong to the same project");
        return project;
    }
}
