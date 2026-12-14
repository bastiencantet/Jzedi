package com.intellij.openapi.project;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.function.Consumer;

/** Open project identities for the owning bridge application. */
public final class ProjectManager implements Disposable {
    private final IdentityHashMap<Project, Registration> open = new IdentityHashMap<>();
    private boolean disposed;

    public static ProjectManager getInstance() {
        return ApplicationManager.getApplication().getService(ProjectManager.class);
    }

    public static ProjectManager getInstanceIfCreated() {
        return ApplicationManager.getApplication().getServiceIfCreated(ProjectManager.class);
    }

    public synchronized Project[] getOpenProjects() {
        return open.keySet().stream().filter(project -> !project.isDisposed()).toArray(Project[]::new);
    }

    synchronized boolean isOpen(Project project) {
        return !project.isDisposed() && open.containsKey(project);
    }

    synchronized boolean isInitialized(Project project) {
        var entry = open.get(project);
        return entry != null && entry.initialized && !project.isDisposed();
    }

    /** Called by the host after it has allocated this project, before its initial render. */
    public synchronized Registration registerOpenProject(Project project) {
        Objects.requireNonNull(project, "project");
        if (disposed || project.isDisposed() || open.containsKey(project)) {
            throw new IllegalStateException("Project cannot be registered in this application");
        }
        var registration = new Registration(project);
        open.put(project, registration);
        return registration;
    }

    /** Defer work for the identities open at submission, rechecking initialization and retirement on the EDT. */
    public void invokeLaterForOpenProjects(Application app, Consumer<? super Project> operation) {
        Objects.requireNonNull(operation, "operation");
        if (app.getServiceIfCreated(ProjectManager.class) != this)
            throw new IllegalArgumentException("Project inventory belongs to another application");
        final java.util.List<WeakReference<Registration>> pending;
        synchronized (this) {
            pending = open.values().stream().map(WeakReference::new).toList();
        }
        if (pending.isEmpty()) return;
        app.invokeLater(() -> {
            for (var reference : pending) {
                var registration = reference.get();
                var project = registration == null ? null : registration.initializedProject();
                if (project != null) operation.accept(project);
            }
        });
    }

    @Override public synchronized void dispose() {
        disposed = true;
        for (var registration : open.values()) registration.project = null;
        open.clear();
    }

    public final class Registration implements AutoCloseable {
        private Project project;
        private boolean initialized;

        private Registration(Project project) { this.project = project; }

        public void initialized() {
            synchronized (ProjectManager.this) {
                if (project != null && !project.isDisposed()) initialized = true;
            }
        }

        private Project initializedProject() {
            synchronized (ProjectManager.this) {
                return initialized && project != null && !project.isDisposed() ? project : null;
            }
        }

        @Override public void close() {
            synchronized (ProjectManager.this) {
                if (project == null) return;
                open.remove(project);
                project = null;
            }
        }
    }
}
