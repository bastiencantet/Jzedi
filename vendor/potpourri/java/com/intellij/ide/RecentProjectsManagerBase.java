package com.intellij.ide;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.lang.ref.WeakReference;
import java.util.List;
import potpourri.WindowPool;

/** A plugin window can see its own approved project, never the desktop's project history. */
public class RecentProjectsManagerBase implements RecentProjectsManager {
    public static final Companion Companion = new Companion();
    private final WeakReference<Project> project;
    private volatile boolean removed;

    public RecentProjectsManagerBase() { this(WindowPool.currentWindowProject()); }
    RecentProjectsManagerBase(Project project) { this.project = new WeakReference<>(project); }

    public static RecentProjectsManagerBase getInstanceEx() { return Companion.getInstanceEx(); }

    public final List<String> getRecentPaths() {
        Project owner = project.get();
        if (removed || owner == null || owner.isDisposed() || owner.isDefault()) return List.of();
        String path = owner.getBasePath();
        return path == null || path.isBlank() ? List.of() : List.of(path);
    }

    @Override public boolean hasPath(String path) {
        return path != null && getRecentPaths().contains(path);
    }

    @Override public void removePath(String path) {
        if (hasPath(path)) removed = true;
    }

    @Override public void updateLastProjectPath() { removed = false; }

    public static final class Companion {
        private Companion() {}
        public RecentProjectsManagerBase getInstanceEx() {
            return ApplicationManager.getApplication().getService(RecentProjectsManagerBase.class);
        }
    }
}
