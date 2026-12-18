package com.intellij.psi.search;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootAccess;
import com.intellij.psi.PsiFile;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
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
                return (project == null || ProjectRootAccess.owns(project)) && file != null && file.isValid() && predicate.test(file);
            }
            @Override public boolean isSearchInModuleContent(Module module) {
                return ProjectRootAccess.owns(project) && !module.isDisposed() && module.getProject() == project;
            }
            @Override public boolean isSearchInLibraries() { return false; }
        };
    }

    public static GlobalSearchScope projectScope(Project project) {
        Objects.requireNonNull(project);
        return matching(project, file -> ProjectFileIndex.getInstance(project).isInContent(file));
    }

    public static GlobalSearchScope allScope(Project project) {
        var content = projectScope(project);
        return new GlobalSearchScope(project) {
            @Override public boolean contains(VirtualFile file) {
                return ProjectRootAccess.owns(project)
                        && (content.contains(file) || ProjectFileIndex.getInstance(project).isInLibrary(file));
            }
            @Override public boolean isSearchInModuleContent(Module module) { return content.isSearchInModuleContent(module); }
            @Override public boolean isSearchInLibraries() { return ProjectRootAccess.owns(project); }
        };
    }

    public static GlobalSearchScope librariesScope(Project project) {
        Objects.requireNonNull(project);
        return new GlobalSearchScope(project) {
            @Override public boolean contains(VirtualFile file) {
                return ProjectRootAccess.owns(project) && ProjectFileIndex.getInstance(project).isInLibrary(file);
            }
            @Override public boolean isSearchInModuleContent(Module module) { return false; }
            @Override public boolean isSearchInLibraries() { return ProjectRootAccess.owns(project); }
        };
    }

    public static GlobalSearchScope everythingScope(Project project) { return allScope(project); }

    public static GlobalSearchScope fileScope(PsiFile file) {
        return file == null || !file.isValid() ? EMPTY_SCOPE : fileScope(file.getProject(), file.getVirtualFile());
    }

    public static GlobalSearchScope fileScope(Project project, VirtualFile file) {
        return file == null ? EMPTY_SCOPE : filesScope(project, List.of(file));
    }

    public static GlobalSearchScope moduleScope(Module module) { return moduleScope(module, true); }
    public static GlobalSearchScope moduleScope(Module module, boolean tests) {
        return moduleScope(module, false, false, tests, false, false, false);
    }
    public static GlobalSearchScope moduleContentScope(Module module) { return moduleScope(module); }
    public static GlobalSearchScope moduleContentWithDependenciesScope(Module module) { return moduleWithDependenciesScope(module); }
    public static GlobalSearchScope moduleWithDependenciesScope(Module module) {
        return moduleScope(module, true, false, true, false, false, false);
    }
    public static GlobalSearchScope moduleWithLibrariesScope(Module module) {
        return moduleScope(module, false, true, true, false, false, false);
    }
    public static GlobalSearchScope moduleWithDependenciesAndLibrariesScope(Module module) {
        return moduleWithDependenciesAndLibrariesScope(module, true);
    }
    public static GlobalSearchScope moduleWithDependenciesAndLibrariesScope(Module module, boolean tests) {
        return moduleScope(module, true, true, tests, false, false, false);
    }
    public static GlobalSearchScope moduleRuntimeScope(Module module, boolean tests) {
        return moduleScope(module, true, true, tests, false, false, false);
    }
    public static GlobalSearchScope moduleWithDependentsScope(Module module) {
        return moduleScope(module, false, false, true, true, false, false);
    }
    public static GlobalSearchScope moduleTestsWithDependentsScope(Module module) {
        return moduleScope(module, false, false, true, true, true, true);
    }
    public static GlobalSearchScope moduleProductionSourceScope(Module module) {
        return moduleScope(module, false, false, false, false, true, false);
    }
    public static GlobalSearchScope moduleTestSourceScope(Module module) {
        return moduleScope(module, false, false, true, false, true, true);
    }

    private static GlobalSearchScope moduleScope(Module module, boolean dependencies, boolean libraries, boolean tests,
                                                 boolean dependents, boolean sourcesOnly, boolean testsOnly) {
        var project = module.getProject();
        return new GlobalSearchScope(project) {
            private boolean live() { return ProjectRootAccess.owns(project) && !module.isDisposed(); }

            private Set<Module> modules() {
                if (!live()) return Set.of();
                var result = new LinkedHashSet<Module>();
                var pending = new ArrayDeque<Module>();
                pending.add(module);
                if (dependents) pending.addAll(ModuleUtilCore.getAllDependentModules(module));
                while (!pending.isEmpty()) {
                    var next = pending.removeFirst();
                    if (!next.isDisposed() && result.add(next) && dependencies)
                        pending.addAll(List.of(ModuleRootManager.getInstance(next).getDependencies(tests)));
                }
                return result;
            }

            @Override public boolean contains(VirtualFile file) {
                if (!live() || file == null || !file.isValid()) return false;
                var index = ProjectFileIndex.getInstance(project);
                var members = modules();
                boolean any = index.getModulesForFile(file, true).stream().anyMatch(members::contains);
                if (any) {
                    if (testsOnly) return index.isInTestSourceContent(file);
                    return (tests || !index.isInTestSourceContent(file)) && (!sourcesOnly || index.isInSourceContent(file));
                }
                if (!libraries) return false;
                for (var entry : index.getOrderEntriesForFile(file)) {
                    if (!(entry instanceof com.intellij.openapi.roots.LibraryOrSdkOrderEntry) || !members.contains(entry.getOwnerModule())) continue;
                    if (!tests && entry instanceof com.intellij.openapi.roots.ExportableOrderEntry dependency
                            && dependency.getScope() == com.intellij.openapi.roots.DependencyScope.TEST) continue;
                    return true;
                }
                return false;
            }

            @Override public boolean isSearchInModuleContent(Module candidate) { return modules().contains(candidate); }
            @Override public boolean isSearchInModuleContent(Module candidate, boolean testSources) {
                return modules().contains(candidate) && (testSources ? tests : !testsOnly);
            }
            @Override public boolean isSearchInLibraries() { return libraries && live(); }
        };
    }

    public static GlobalSearchScope notScope(GlobalSearchScope scope) {
        Objects.requireNonNull(scope);
        var project = scope.getProject();
        return new GlobalSearchScope(project) {
            @Override public boolean contains(VirtualFile file) {
                return file != null && file.isValid() && (project == null || allScope(project).contains(file)) && !scope.contains(file);
            }
            @Override public boolean isSearchInModuleContent(Module module) {
                return module != null && !module.isDisposed() && (project == null || module.getProject() == project)
                        && !scope.isSearchInModuleContent(module);
            }
            @Override public boolean isSearchInLibraries() { return project == null || ProjectRootAccess.owns(project); }
        };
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
        if (other instanceof LocalSearchScope local) {
            var files = local.getVirtualFiles();
            if (files.length == 0) return this;
            var owner = local.getScope()[0].getProject();
            for (var element : local.getScope())
                if (element.getProject() != owner) throw new IllegalArgumentException("Mixed local scope projects");
            return uniteWith(filesScope(owner, List.of(files)));
        }
        throw new UnsupportedOperationException("Unknown search scope");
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
