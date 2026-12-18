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
    private volatile boolean disposed;
    private final Project defaultProject = new DefaultProject();

    public static ProjectManager getInstance() {
        return ApplicationManager.getApplication().getService(ProjectManager.class);
    }

    public static ProjectManager getInstanceIfCreated() {
        return ApplicationManager.getApplication().getServiceIfCreated(ProjectManager.class);
    }

    public Project getDefaultProject() {
        if (disposed) throw new IllegalStateException("The owning application has been disposed");
        return defaultProject;
    }

    private final class DefaultProject implements Project {
        @Override public String getName() { return "Default Project"; }
        @Override public boolean isDefault() { return true; }
        @Override public boolean isDisposed() { return disposed; }
        @Override public boolean isInitialized() { return !disposed; }
        @Override public String getLocationHash() { return "default"; }

        private void requireOwner() {
            if (disposed || ProjectManager.getInstanceIfCreated() != ProjectManager.this)
                throw new IllegalStateException("The default project belongs to a different or disposed application");
        }

        @Override public <T> T getService(Class<T> type) {
            requireOwner();
            return Project.super.getService(type);
        }

        @Override public <T> T getServiceIfCreated(Class<T> type) {
            requireOwner();
            return Project.super.getServiceIfCreated(type);
        }

        @Override public <T> T getUserData(com.intellij.openapi.util.Key<T> key) {
            requireOwner();
            return Project.super.getUserData(key);
        }

        @Override public <T> void putUserData(com.intellij.openapi.util.Key<T> key, T value) {
            requireOwner();
            Project.super.putUserData(key, value);
        }

        @Override public <T> T putUserDataIfAbsent(com.intellij.openapi.util.Key<T> key, T value) {
            requireOwner();
            return Project.super.putUserDataIfAbsent(key, value);
        }

        @Override public <T> boolean replace(com.intellij.openapi.util.Key<T> key, T previous, T replacement) {
            requireOwner();
            return Project.super.replace(key, previous, replacement);
        }

        @Override public com.intellij.util.messages.MessageBus getMessageBus() {
            requireOwner();
            return Project.super.getMessageBus();
        }

        @Override public void save() {
            requireOwner();
            Project.super.save();
        }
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
        if (disposed || project.isDefault() || project.isDisposed() || open.containsKey(project)) {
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

    /** Observe one project registration without retaining a closed or reopened project. */
    public boolean observeInitialization(Project project, Runnable ready, Runnable retired) {
        synchronized (this) {
            var registration = open.get(project);
            if (disposed || registration == null || project.isDisposed()) return false;
            registration.onClose.add(Objects.requireNonNull(retired));
            if (!registration.initialized) {
                registration.onReady.add(Objects.requireNonNull(ready));
                return true;
            }
        }
        ready.run();
        return true;
    }

    @Override public void dispose() {
        java.util.List<Registration> registrations;
        synchronized (this) {
            disposed = true;
            registrations = java.util.List.copyOf(open.values());
        }
        registrations.forEach(Registration::close);
    }

    public final class Registration implements AutoCloseable {
        private Project project;
        private boolean initialized;
        private final java.util.List<Runnable> onReady = new java.util.ArrayList<>();
        private final java.util.List<Runnable> onClose = new java.util.ArrayList<>();

        private Registration(Project project) { this.project = project; }

        public void initialized() {
            java.util.List<Runnable> pending;
            synchronized (ProjectManager.this) {
                if (project == null || project.isDisposed() || disposed || initialized) return;
                initialized = true;
                pending = java.util.List.copyOf(onReady);
                onReady.clear();
            }
            pending.forEach(Runnable::run);
        }

        private Project initializedProject() {
            synchronized (ProjectManager.this) {
                return initialized && project != null && !project.isDisposed() ? project : null;
            }
        }

        @Override public void close() {
            java.util.List<Runnable> cleanup;
            synchronized (ProjectManager.this) {
                if (project == null) return;
                open.remove(project);
                project = null;
                onReady.clear();
                cleanup = java.util.List.copyOf(onClose);
                onClose.clear();
            }
            cleanup.forEach(Runnable::run);
        }
    }
}
