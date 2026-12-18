package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.libraries.Library;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.PathsList;
import com.intellij.util.Processor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public abstract class OrderEnumerator {
    public abstract OrderEnumerator productionOnly();
    public abstract OrderEnumerator compileOnly();
    public abstract OrderEnumerator runtimeOnly();
    public abstract OrderEnumerator withoutSdk();
    public abstract OrderEnumerator withoutLibraries();
    public abstract OrderEnumerator withoutDepModules();
    public abstract OrderEnumerator withoutModuleSourceEntries();
    public abstract OrderEnumerator recursively();
    public abstract OrderEnumerator exportedOnly();
    public abstract OrderEnumerator satisfying(Condition<? super OrderEntry> condition);
    public abstract OrderRootsEnumerator roots(OrderRootType type);
    public abstract void forEach(Processor<? super OrderEntry> processor);
    public abstract void forEachLibrary(Processor<? super Library> processor);
    public abstract void forEachModule(Processor<? super Module> processor);
    public abstract <R> R process(RootPolicy<R> policy, R initial);

    public OrderEnumerator librariesOnly() { return satisfying(entry -> entry instanceof LibraryOrderEntry); }
    public OrderEnumerator sdkOnly() { return satisfying(entry -> entry instanceof JdkOrderEntry); }
    public OrderRootsEnumerator classes() { return roots(OrderRootType.CLASSES); }
    public OrderRootsEnumerator sources() { return roots(OrderRootType.SOURCES); }
    public VirtualFile[] getClassesRoots() { return classes().getRoots(); }
    public VirtualFile[] getSourceRoots() { return sources().getRoots(); }
    public VirtualFile[] getAllLibrariesAndSdkClassesRoots() { return withoutModuleSourceEntries().getClassesRoots(); }
    public VirtualFile[] getAllSourceRoots() { return getSourceRoots(); }
    public PathsList getPathsList() { return classes().getPathsList(); }
    public PathsList getSourcePathsList() { return sources().getPathsList(); }

    public static OrderEnumerator orderEntries(Module module) { return ModuleRootManager.getInstance(module).orderEntries(); }
    public static OrderEnumerator orderEntries(Project project) { return forModules(List.of(ModuleManager.getInstance(project).getModules())); }

    static OrderEnumerator forModel(ModuleRootModel model) { return new Local(List.of(model.getModule()), model); }
    static OrderEnumerator forModules(Collection<? extends Module> modules) { return new Local(List.copyOf(modules), null); }

    private static final class Local extends OrderEnumerator {
        private final List<Module> start;
        private final ModuleRootModel firstModel;
        private final List<Condition<? super OrderEntry>> filters = new ArrayList<>();
        private boolean production;
        private boolean compile;
        private boolean runtime;
        private boolean sdk = true;
        private boolean libraries = true;
        private boolean dependencies = true;
        private boolean moduleSource = true;
        private boolean recursive;
        private boolean exported;

        Local(List<Module> start, ModuleRootModel firstModel) {
            this.start = start;
            this.firstModel = firstModel;
        }

        @Override public OrderEnumerator productionOnly() { production = true; return this; }
        @Override public OrderEnumerator compileOnly() { compile = true; runtime = false; return this; }
        @Override public OrderEnumerator runtimeOnly() { runtime = true; compile = false; return this; }
        @Override public OrderEnumerator withoutSdk() { sdk = false; return this; }
        @Override public OrderEnumerator withoutLibraries() { libraries = false; return this; }
        @Override public OrderEnumerator withoutDepModules() { dependencies = false; return this; }
        @Override public OrderEnumerator withoutModuleSourceEntries() { moduleSource = false; return this; }
        @Override public OrderEnumerator recursively() { recursive = true; return this; }
        @Override public OrderEnumerator exportedOnly() { exported = true; return this; }
        @Override public OrderEnumerator satisfying(Condition<? super OrderEntry> condition) {
            filters.add(Objects.requireNonNull(condition));
            return this;
        }

        @Override public void forEach(Processor<? super OrderEntry> processor) { visit(processor); }

        @Override public void forEachLibrary(Processor<? super Library> processor) {
            var visited = new LinkedHashSet<Library>();
            visit(entry -> {
                if (!(entry instanceof LibraryOrderEntry library)) return true;
                var value = library.getLibrary();
                return value == null || !visited.add(value) || processor.process(value);
            });
        }

        @Override public void forEachModule(Processor<? super Module> processor) {
            var visited = new LinkedHashSet<Module>();
            for (var module : start)
                if (visited.add(module) && !module.isDisposed() && !processor.process(module)) return;
            visit(entry -> {
                if (!(entry instanceof ModuleOrderEntry dependency)) return true;
                var module = dependency.getModule();
                return module == null || !visited.add(module) || processor.process(module);
            });
        }

        @Override public <R> R process(RootPolicy<R> policy, R initial) {
            var result = new java.util.concurrent.atomic.AtomicReference<>(initial);
            visit(entry -> {
                result.set(entry.accept(policy, result.get()));
                return true;
            });
            return result.get();
        }

        private void visit(Processor<? super OrderEntry> processor) {
            var visited = new LinkedHashSet<Module>();
            for (var module : start) if (!visit(module, visited, processor)) return;
        }

        private boolean visit(Module module, Set<Module> visited, Processor<? super OrderEntry> processor) {
            if (module == null || module.isDisposed() || !ProjectRootAccess.owns(module.getProject()) || !visited.add(module))
                return true;
            var model = firstModel != null && firstModel.getModule() == module ? firstModel : ModuleRootManager.getInstance(module);
            for (var entry : model.getOrderEntries()) {
                com.intellij.openapi.progress.ProgressManager.checkCanceled();
                if (!passes(entry)) continue;
                if (!processor.process(entry)) return false;
                if (recursive && entry instanceof ModuleOrderEntry dependency && !visit(dependency.getModule(), visited, processor))
                    return false;
            }
            return true;
        }

        private boolean passes(OrderEntry entry) {
            if (!entry.isValid() || !sdk && entry instanceof JdkOrderEntry
                    || !libraries && entry instanceof LibraryOrderEntry || !dependencies && entry instanceof ModuleOrderEntry
                    || !moduleSource && entry instanceof ModuleSourceOrderEntry) return false;
            if (entry instanceof ExportableOrderEntry dependency) {
                if (exported && !dependency.isExported()) return false;
                var scope = dependency.getScope();
                if (production && scope == DependencyScope.TEST) return false;
                if (compile && !(production ? scope.isForProductionCompile() : scope.isForTestCompile())) return false;
                if (runtime && !(production ? scope.isForProductionRuntime() : scope.isForTestRuntime())) return false;
            }
            for (var filter : filters) if (!filter.value(entry)) return false;
            return true;
        }

        @Override public OrderRootsEnumerator roots(OrderRootType type) {
            Objects.requireNonNull(type);
            return new OrderRootsEnumerator() {
                private boolean withoutSelf;
                private boolean useCache;
                private List<VirtualFile> cached;
                private long revision = -1;

                @Override public VirtualFile[] getRoots() {
                    long nextRevision = 0;
                    for (var module : start) {
                        if (module.isDisposed() || !ProjectRootAccess.owns(module.getProject())) {
                            cached = null;
                            break;
                        }
                        nextRevision = 31 * nextRevision + ProjectRootManager.getInstance(module.getProject()).getModificationCount();
                    }
                    if (useCache && cached != null && revision == nextRevision && cached.stream().allMatch(VirtualFile::isValid))
                        return cached.toArray(VirtualFile[]::new);
                    var roots = new LinkedHashSet<VirtualFile>();
                    visit(entry -> {
                        if (withoutSelf && type == OrderRootType.CLASSES && entry instanceof ModuleSourceOrderEntry
                                && start.contains(entry.getOwnerModule())) return true;
                        VirtualFile[] files;
                        if (type == OrderRootType.SOURCES && production && entry instanceof ModuleSourceOrderEntry) {
                            files = ModuleRootManager.getInstance(entry.getOwnerModule()).getSourceRoots(false);
                        } else files = entry.getFiles(type);
                        for (var file : files) if (file != null && file.isValid()) roots.add(file);
                        return true;
                    });
                    if (useCache && firstModel == null) {
                        cached = List.copyOf(roots);
                        revision = nextRevision;
                    }
                    return roots.toArray(VirtualFile[]::new);
                }
                @Override public String[] getUrls() { return java.util.Arrays.stream(getRoots()).map(VirtualFile::getUrl).toArray(String[]::new); }
                @Override public PathsList getPathsList() {
                    var paths = new PathsList();
                    collectPaths(paths);
                    return paths;
                }
                @Override public void collectPaths(PathsList list) { for (var root : getRoots()) list.add(root); }
                @Override public OrderRootsEnumerator usingCache() { useCache = true; return this; }
                @Override public OrderRootsEnumerator withoutSelfModuleOutput() { withoutSelf = true; cached = null; return this; }
            };
        }
    }
}
