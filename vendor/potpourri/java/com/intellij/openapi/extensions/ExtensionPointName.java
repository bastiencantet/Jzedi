package com.intellij.openapi.extensions;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.List;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;

public final class ExtensionPointName<T> extends BaseExtensionPointName<T> {
    private final String name;
    private final Class<T> extensionType;
    public ExtensionPointName() { this(null, null, false); }
    public ExtensionPointName(String name) { this(name, null); }
    public ExtensionPointName(String name, Class<T> extensionType) {
        this(java.util.Objects.requireNonNull(name), extensionType, true);
    }
    private ExtensionPointName(String name, Class<T> extensionType, boolean delegate) {
        super(name);
        this.name = delegate ? name : null;
        this.extensionType = extensionType;
    }
    public static final Companion Companion = new Companion();
    private static final WeakHashMap<ClassLoader,java.util.Map<String, ExtensionPointName<?>>> points = new WeakHashMap<>();
    public static final class Companion {
        public <S> ExtensionPointName<S> create(String name) { return ExtensionPointName.create(name); }
    }
    public static <S> ExtensionPointName<S> create(String name) {
        return new ExtensionPointName<>(name);
    }

    @SuppressWarnings("unchecked")
    private static synchronized <S> ExtensionPointName<S> point(ClassLoader loader, String name) {
        return (ExtensionPointName<S>) points.computeIfAbsent(loader, ignored -> new java.util.HashMap<>())
                .computeIfAbsent(name, key -> new ExtensionPointName<>(key, null, false));
    }

    public static void declare(ClassLoader loader, String point, String className) {
        ExtensionPointName<?> extension = point(loader, point);
        synchronized (extension) {
            extension.declarations.add(className);
        }
        extension.changed(loader);
    }

    public static void declareProjectPoint(ClassLoader loader, String name, String contract) {
        var extension = point(loader, name);
        synchronized (extension) {
            if (extension.projectContract != null && !extension.projectContract.equals(contract))
                throw new IllegalArgumentException("Conflicting project extension point " + name);
            extension.projectContract = Objects.requireNonNull(contract);
        }
    }

    private final List<String> declarations = new ArrayList<>();
    private int applicationLoaded;
    private final List<T> loaded = new ArrayList<>();
    private String projectContract;
    private volatile boolean retired;
    private final IdentityHashMap<Project, AreaEntries> projectEntries = new IdentityHashMap<>();

    private static final class AreaEntries {
        int loaded;
        boolean initializing;
        final List<Object> instances = new ArrayList<>();
    }

    public static synchronized void release(ClassLoader loader) {
        var scoped = points.remove(loader);
        if (scoped != null) scoped.values().forEach(point -> point.retired = true);
    }
    private final WeakHashMap<ClassLoader,List<WeakReference<T>>> entries = new WeakHashMap<>();
    private final WeakHashMap<ClassLoader,List<Runnable>> listeners = new WeakHashMap<>();
    private ClassLoader loader() { return Thread.currentThread().getContextClassLoader(); }

    public void addChangeListener(kotlinx.coroutines.CoroutineScope scope, Runnable listener) {
        if (name != null) {
            ExtensionPointName.<T>point(loader(), name).addChangeListener(scope, listener);
            return;
        }
        ClassLoader owner = loader();
        Runnable registered = listener::run;
        synchronized (this) {
            listeners.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(registered);
        }
        ScopeLifetime.removeOnCompletion(scope, () -> {
            synchronized (this) {
                var current = listeners.get(owner);
                if (current != null) {
                    current.remove(registered);
                    if (current.isEmpty()) listeners.remove(owner);
                }
            }
        });
    }

    private static final class ScopeLifetime {
        static void removeOnCompletion(kotlinx.coroutines.CoroutineScope scope, Runnable remove) {
            var job = (kotlinx.coroutines.Job)scope.getCoroutineContext().get(kotlinx.coroutines.Job.Key);
            if (job == null) {
                remove.run();
                throw new IllegalArgumentException("The listener scope has no Job");
            }
            job.invokeOnCompletion(cause -> {
                remove.run();
                return kotlin.Unit.INSTANCE;
            });
        }
    }

    public void register(T entry) {
        if (name != null) {
            ExtensionPointName.<T>point(loader(), name).register(entry);
            return;
        }
        ClassLoader owner = loader();
        synchronized (this) {
            if (projectContract != null)
                throw new IllegalArgumentException("A project extension cannot be registered in the application area");
            remember(owner, entry);
        }
        changed(owner);
    }

    private void remember(ClassLoader owner, T entry) {
        entries.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(new WeakReference<>(entry));
    }

    private void changed(ClassLoader owner) {
        List<Runnable> callbacks;
        synchronized (this) {
            callbacks = List.copyOf(listeners.getOrDefault(owner, List.of()));
        }
        for (var callback : callbacks) callback.run();
    }

    public synchronized List<T> getExtensionList() {
        if (name != null) return ExtensionPointName.<T>point(loader(), name).getExtensionList();
        if (projectContract != null) return List.of();
        while (applicationLoaded < declarations.size()) {
            String name = declarations.get(applicationLoaded++);
            try {
                Class<?> type = Class.forName(name, false, loader());
                @SuppressWarnings("unchecked")
                T value = (T) ApplicationManager.createExtension(type);
                loaded.add(value);
                remember(loader(), value);
            } catch (ReflectiveOperationException | LinkageError error) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Cannot load " + name, error);
            }
        }
        return entries.getOrDefault(loader(), List.of()).stream()
            .map(WeakReference::get).filter(java.util.Objects::nonNull).toList();
    }
    public T[] getExtensions() {
        var caller = loader();
        var resolved = name == null ? this : ExtensionPointName.<T>point(caller, name);
        return resolved.applicationExtensions(caller, extensionType);
    }

    private synchronized T[] applicationExtensions(ClassLoader caller, Class<T> requested) {
        if (projectContract != null) return array(projectExtensionType(caller), List.of());
        return array(requested, getExtensionList());
    }

    private Class<?> projectExtensionType(ClassLoader caller) {
        try {
            return Class.forName(projectContract, false, caller);
        } catch (ClassNotFoundException failure) {
            throw new IllegalStateException("Cannot resolve project extension contract " + projectContract, failure);
        }
    }

    public T[] getExtensions(AreaInstance area) {
        if (area == null) return getExtensions();
        if (!(area instanceof Project project))
            throw new IllegalArgumentException("Unsupported extension area");
        var caller = potpourri.WindowPool.pluginCallerLoader();
        if (potpourri.WindowPool.isWindowDisposed(caller)) return array(extensionType, List.of());
        var owner = potpourri.WindowPool.windowOwnerOf(caller);
        if (!project.isDisposed() && owner != null && potpourri.WindowPool.windowProjectOf(owner) != project)
            throw new IllegalArgumentException("The project extension area belongs to another window");
        if (name == null) return array(extensionType, List.of());
        return ExtensionPointName.<T>point(caller, name).projectExtensions(caller, project, extensionType);
    }

    private synchronized T[] projectExtensions(ClassLoader caller, Project project, Class<T> requested) {
        if (projectContract == null) return array(requested, List.of());
        Class<?> contract = projectExtensionType(caller);
        if (requested != null && !requested.isAssignableFrom(contract))
            throw new IllegalArgumentException("Incompatible project extension contract " + projectContract);
        projectEntries.keySet().removeIf(Project::isDisposed);
        if (project.isDisposed()) return array(contract, List.of());
        if (retired) return array(contract, List.of());
        var area = projectEntries.computeIfAbsent(project, ignored -> new AreaEntries());
        if (area.initializing) return array(contract, area.instances);
        area.initializing = true;
        try {
            while (!retired && !project.isDisposed() && area.loaded < declarations.size()) {
                String implementation = declarations.get(area.loaded);
                try {
                    var type = Class.forName(implementation, false, caller).asSubclass(contract);
                    Object extension = ApplicationManager.createExtension(type, project);
                    if (!retired && !project.isDisposed()) area.instances.add(extension);
                } catch (java.lang.reflect.InvocationTargetException failure) {
                    if (failure.getCause() instanceof com.intellij.openapi.progress.ProcessCanceledException canceled)
                        throw canceled;
                    logProjectExtensionFailure(implementation, failure);
                } catch (ReflectiveOperationException | ClassCastException | LinkageError failure) {
                    logProjectExtensionFailure(implementation, failure);
                }
                area.loaded++;
            }
        } finally {
            area.initializing = false;
        }
        if (retired || project.isDisposed() || potpourri.WindowPool.isWindowDisposed(caller)) {
            projectEntries.remove(project);
            return array(contract, List.of());
        }
        return array(contract, area.instances);
    }

    private void logProjectExtensionFailure(String implementation, Throwable failure) {
        System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                "Cannot load project extension " + implementation, failure);
    }

    @SuppressWarnings("unchecked")
    private static <S> S[] array(Class<?> component, List<?> values) {
        return (S[]) (component == null ? values.toArray()
                : values.toArray(size -> (Object[]) Array.newInstance(component, size)));
    }

    public T findFirstSafe(java.util.function.Predicate<? super T> predicate) {
        for (T entry : getExtensionList()) {
            try { if (predicate.test(entry)) return entry; }
            catch (RuntimeException | LinkageError error) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Extension failed", error);
            }
        }
        return null;
    }
    public <S extends T> S findExtension(Class<S> type) {
        for (T entry : getExtensionList()) if (type.isInstance(entry)) return type.cast(entry);
        return null;
    }
}
