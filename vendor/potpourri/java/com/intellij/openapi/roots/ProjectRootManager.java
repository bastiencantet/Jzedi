package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.RootsChangeRescanningInfo;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.ex.ProjectRootManagerEx;
import com.intellij.openapi.roots.libraries.LibraryTablesRegistrar;
import com.intellij.openapi.util.SimpleModificationTracker;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

public abstract class ProjectRootManager extends SimpleModificationTracker {
    protected ProjectRootManager() {}

    public static ProjectRootManager getInstance(Project project) { return project.getService(LocalRoots.class); }
    public abstract ProjectFileIndex getFileIndex();
    public abstract OrderEnumerator orderEntries();
    public abstract OrderEnumerator orderEntries(Collection<? extends Module> modules);
    public abstract VirtualFile[] getContentRootsFromAllModules();
    public abstract List<String> getContentRootUrls();
    public abstract VirtualFile[] getContentRoots();
    public abstract VirtualFile[] getContentSourceRoots();
    public abstract Sdk getProjectSdk();
    public abstract String getProjectSdkName();
    public abstract String getProjectSdkTypeName();
    public abstract void setProjectSdk(Sdk sdk);
    public abstract void setProjectSdkName(String name, String type);
    public abstract ModuleRootManager getModuleRootManager(Module module);

    public static void fireRootsChanged(Project project) {
        if (ProjectRootAccess.owns(project)) ((LocalRoots) getInstance(project)).changed();
    }

    private record SdkState(Sdk sdk, String name, String type) {}

    private static final class LocalRoots extends ProjectRootManagerEx {
        private final Project project;
        private final List<ProjectJdkListener> sdkListeners = new CopyOnWriteArrayList<>();
        private final ThreadLocal<Integer> batchDepth = ThreadLocal.withInitial(() -> 0);
        private final ThreadLocal<Boolean> pending = ThreadLocal.withInitial(() -> false);
        private volatile SdkState sdk = new SdkState(null, null, null);

        private LocalRoots(Project project) { this.project = project; }

        @Override public ProjectFileIndex getFileIndex() { return ProjectFileIndex.getInstance(project); }
        @Override public OrderEnumerator orderEntries() { return OrderEnumerator.orderEntries(project); }

        @Override public OrderEnumerator orderEntries(Collection<? extends Module> modules) {
            for (var module : modules) {
                if (module.getProject() != project) throw new IllegalArgumentException("Expected modules from this project");
            }
            return OrderEnumerator.forModules(modules);
        }

        @Override public VirtualFile[] getContentRootsFromAllModules() { return getContentRoots(); }
        @Override public List<String> getContentRootUrls() {
            if (!ProjectRootAccess.owns(project)) return List.of();
            var urls = new LinkedHashSet<String>();
            for (var module : ModuleManager.getInstance(project).getModules())
                urls.addAll(Arrays.asList(getModuleRootManager(module).getContentRootUrls()));
            return List.copyOf(urls);
        }

        @Override public VirtualFile[] getContentRoots() { return collect(ModuleRootManager::getContentRoots); }
        @Override public VirtualFile[] getContentSourceRoots() { return collect(ModuleRootManager::getSourceRoots); }

        private VirtualFile[] collect(Function<ModuleRootManager, VirtualFile[]> selector) {
            if (!ProjectRootAccess.owns(project)) return VirtualFile.EMPTY_ARRAY;
            var files = new LinkedHashSet<VirtualFile>();
            for (var module : ModuleManager.getInstance(project).getModules())
                files.addAll(Arrays.asList(selector.apply(getModuleRootManager(module))));
            return files.toArray(VirtualFile[]::new);
        }

        @Override public Sdk getProjectSdk() { return ProjectRootAccess.owns(project) ? sdk.sdk : null; }
        @Override public String getProjectSdkName() { return ProjectRootAccess.owns(project) ? sdk.name : null; }
        @Override public String getProjectSdkTypeName() { return ProjectRootAccess.owns(project) ? sdk.type : null; }
        @Override public void setProjectSdk(Sdk value) {
            var type = value == null ? null : value.getSdkType();
            setSdk(new SdkState(value, value == null ? null : value.getName(), type == null ? null : type.getName()));
        }
        @Override public void setProjectSdkName(String name, String type) {
            var old = sdk;
            var entry = Objects.equals(old.name, name) && Objects.equals(old.type, type) ? old.sdk : null;
            setSdk(new SdkState(entry, name, type));
        }

        private void setSdk(SdkState value) {
            if (!ProjectRootAccess.owns(project)) throw new IllegalStateException("The project roots are closed or belong to another worker");
            if (value.equals(sdk)) return;
            try (var change = withRootsChange(RootsChangeRescanningInfo.RESCAN_DEPENDENCIES_IF_NEEDED)) {
                sdk = value;
                pending.set(true);
                for (var listener : sdkListeners) listener.projectJdkChanged();
            } catch (RuntimeException | Error failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalStateException("Could not close the SDK roots change", failure);
            }
        }

        @Override public ModuleRootManager getModuleRootManager(Module module) {
            if (module.getProject() != project) throw new IllegalArgumentException("The module belongs to another project");
            return ModuleRootManager.getInstance(module);
        }

        @Override public long getModificationCount() {
            return super.getModificationCount() + (ProjectRootAccess.owns(project)
                    ? LibraryTablesRegistrar.getInstance().getModificationCount(project) : 0);
        }

        @Override public void addProjectJdkListener(ProjectJdkListener listener) { sdkListeners.add(Objects.requireNonNull(listener)); }
        @Override public void removeProjectJdkListener(ProjectJdkListener listener) { sdkListeners.remove(listener); }

        @Override public void makeRootsChange(Runnable change, boolean fileTypes, boolean fireEvents) {
            if (fireEvents) makeRootsChange(change, RootsChangeRescanningInfo.TOTAL_RESCAN);
            else {
                change.run();
                incModificationCount();
            }
        }

        @Override public void makeRootsChange(Runnable change, RootsChangeRescanningInfo rescanning) {
            try (var scope = beginChange()) {
                change.run();
                pending.set(true);
            }
        }

        @Override public AutoCloseable withRootsChange(RootsChangeRescanningInfo rescanning) {
            var scope = beginChange();
            pending.set(true);
            return scope;
        }

        private Scope beginChange() {
            if (!ProjectRootAccess.owns(project)) throw new IllegalStateException("The project roots are closed");
            int depth = batchDepth.get();
            if (depth == 0) project.getMessageBus().syncPublisher(ModuleRootListener.TOPIC)
                    .beforeRootsChange(new ModuleRootEvent(project));
            batchDepth.set(depth + 1);
            return new Scope(this, Thread.currentThread());
        }

        @Override public List<VirtualFile> markRootsForRefresh() { return List.of(getContentRoots()); }
        @Override public void mergeRootsChangesDuring(Runnable change) { try (var scope = beginChange()) { change.run(); } }
        @Override public void clearScopesCachesForModules() { incModificationCount(); }

        void changed() {
            if (batchDepth.get() > 0) pending.set(true);
            else publishChange();
        }

        private void publishChange() {
            incModificationCount();
            if (ProjectRootAccess.owns(project))
                project.getMessageBus().syncPublisher(ModuleRootListener.TOPIC).rootsChanged(new ModuleRootEvent(project));
        }
    }

    private static final class Scope implements AutoCloseable {
        private final LocalRoots roots;
        private final Thread thread;
        private boolean closed;
        Scope(LocalRoots roots, Thread thread) { this.roots = roots; this.thread = thread; }

        @Override public void close() {
            if (closed) return;
            if (Thread.currentThread() != thread) throw new IllegalStateException("The roots change belongs to another thread");
            closed = true;
            int depth = roots.batchDepth.get() - 1;
            if (depth > 0) roots.batchDepth.set(depth);
            else {
                roots.batchDepth.remove();
                boolean changed = roots.pending.get();
                roots.pending.remove();
                if (changed) roots.publishChange();
            }
        }
    }
}
