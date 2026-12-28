package com.intellij.openapi.application;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Computable;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

public final class ApplicationManager extends com.intellij.openapi.util.UserDataHolderBase implements Application {
    private static final Map<ClassLoader, ApplicationManager> apps = new WeakHashMap<>();
    private final WeakReference<ClassLoader> ownerLoader;
    private final java.util.concurrent.locks.ReentrantReadWriteLock access =
        new java.util.concurrent.locks.ReentrantReadWriteLock(true);

    private final java.util.concurrent.locks.ReentrantLock writeIntent =
        new java.util.concurrent.locks.ReentrantLock(true);

    private ApplicationManager(ClassLoader loader) {
        ownerLoader = new WeakReference<>(loader == null ? ApplicationManager.class.getClassLoader() : loader);
    }

    private long revision;
    private volatile boolean disposed;
    private boolean disposingServices;
    public boolean isDisposed() { return disposed; }
    long revision() { return revision; }

    @Override public void invokeLater(Runnable action, ModalityState state, com.intellij.openapi.util.Condition<?> expired) {
        Objects.requireNonNull(action);
        Objects.requireNonNull(state);
        Objects.requireNonNull(expired);
        var owner = ownerLoader.get();
        if (owner == null || disposed || potpourri.WindowPool.isWindowDisposed(owner)) return;
        // A window retires before its application services finish disposal.
        Application.super.invokeLater(() -> {
            if (!potpourri.WindowPool.isWindowDisposed(owner)) {
                runWithOwner(owner, () -> {
                    if (!disposed && !expired.value(null) && !disposed && !potpourri.WindowPool.isWindowDisposed(owner))
                        action.run();
                });
            }
        }, state, com.intellij.openapi.util.Condition.FALSE);
    }

    @Override public void invokeAndWait(Runnable action, ModalityState state) {
        Objects.requireNonNull(action);
        var owner = ownerLoader.get();
        if (owner == null || disposed || potpourri.WindowPool.isWindowDisposed(owner))
            throw new com.intellij.openapi.progress.ProcessCanceledException();
        Application.super.invokeAndWait(() -> {
            if (potpourri.WindowPool.isWindowDisposed(owner))
                throw new com.intellij.openapi.progress.ProcessCanceledException();
            runWithOwner(owner, action);
        }, state);
    }

    private static void runWithOwner(ClassLoader owner, Runnable action) {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        thread.setContextClassLoader(owner);
        try { action.run(); }
        finally { thread.setContextClassLoader(previous); }
    }

    public boolean isReadAccessAllowed() {
        return access.getReadHoldCount() > 0 || writeIntent.isHeldByCurrentThread() || isWriteAccessAllowed();
    }
    public boolean isWriteAccessAllowed() { return access.isWriteLockedByCurrentThread(); }
    @Override public boolean holdsReadLock() { return access.getReadHoldCount() > 0; }
    @Override public boolean isWriteIntentLockAcquired() { return writeIntent.isHeldByCurrentThread(); }

    public void runReadAction(Runnable operation) {
        access.readLock().lock();
        try { operation.run(); }
        finally { access.readLock().unlock(); }
    }

    @Override public <T> T runReadAction(Computable<T> operation) {
        return computeRead(operation::compute);
    }

    @Override public <T, E extends Throwable> T runReadAction(com.intellij.openapi.util.ThrowableComputable<T, E> operation) throws E {
        return computeRead(operation);
    }

    private <T, E extends Throwable> T computeRead(com.intellij.openapi.util.ThrowableComputable<T, E> operation) throws E {
        Objects.requireNonNull(operation);
        checkReadComputationActive();
        var lock = access.readLock();
        if (ProgressManager.getInstance().isInNonCancelableSection()) {
            lock.lock();
        } else {
            // Keep indicator cancellation observable while a writer holds the lock.
            try {
                while (!lock.tryLock(50, TimeUnit.MILLISECONDS)) checkReadComputationActive();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new ProcessCanceledException(stopped);
            }
        }
        try {
            checkReadComputationActive();
            return operation.compute();
        } finally {
            lock.unlock();
        }
    }

    private void checkReadComputationActive() {
        var owner = ownerLoader.get();
        if (disposed || owner == null || potpourri.WindowPool.isWindowDisposed(owner))
            throw new ProcessCanceledException();
        ProgressManager.checkCanceled();
    }

    public void runWriteAction(Runnable operation) {
        write(null, operation);
    }

    @Override public <T, E extends Throwable> T runWriteIntentReadAction(
            com.intellij.openapi.util.ThrowableComputable<T, E> operation) throws E {
        Objects.requireNonNull(operation);
        if (access.getReadHoldCount() > 0 && !writeIntent.isHeldByCurrentThread())
            throw new IllegalStateException("Cannot acquire write intent from a read action");
        writeIntent.lock();
        try { return operation.compute(); }
        finally { writeIntent.unlock(); }
    }

    boolean write(Long expectedRevision, Runnable operation) {
        if (access.getReadHoldCount() > 0 && !isWriteAccessAllowed()) {
            throw new IllegalStateException("Cannot upgrade a read action to a write action");
        }
        writeIntent.lock();
        try {
            // A stale result must not announce a write action that never runs.
            if (expectedRevision != null && revision != expectedRevision) return false;
            announce(operation, ApplicationListener::beforeWriteActionStart);
            access.writeLock().lock();
            try {
                announce(operation, ApplicationListener::writeActionStarted);
                try { com.intellij.lang.LightTreeEdit.run(null, null, operation); }
                finally {
                    revision++;
                    announce(operation, ApplicationListener::writeActionFinished);
                }
            } finally {
                access.writeLock().unlock();
                announce(operation, ApplicationListener::afterWriteActionFinished);
            }
            return true;
        } finally {
            writeIntent.unlock();
        }
    }

    private final java.util.concurrent.CopyOnWriteArrayList<ApplicationListener> applicationListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override public void addApplicationListener(ApplicationListener listener, com.intellij.openapi.Disposable parent) {
        applicationListeners.add(Objects.requireNonNull(listener));
        com.intellij.openapi.util.Disposer.register(parent, () -> applicationListeners.remove(listener));
    }

    private void announce(Object action, java.util.function.BiConsumer<ApplicationListener, Object> event) {
        for (var listener : applicationListeners) {
            try { event.accept(listener, action); }
            catch (RuntimeException | LinkageError failure) {
                com.intellij.openapi.diagnostic.Logger.getInstance(ApplicationManager.class).error(failure);
            }
        }
    }

    boolean publishReadResult(long expectedRevision, Runnable callback) {
        writeIntent.lock();
        access.writeLock().lock();
        try {
            if (disposed || revision != expectedRevision) return false;
            callback.run();
            return true;
        } finally {
            access.writeLock().unlock();
            writeIntent.unlock();
        }
    }

    private final Map<Class<?>, Object> services = new HashMap<>();
    private final java.util.List<ScalarComponentSetting<?>> componentSettings = new java.util.ArrayList<>();
    private final java.util.List<ProjectComponentSetting<?>> workspaceSettings = new java.util.ArrayList<>();
    private final Map<Project, List<ScalarComponentSetting<?>>> workspaceBooleans = new IdentityHashMap<>();

    public static void reconcileWorkspaceSettings(Project project) {
        if (project == null || project.isDisposed()) return;
        var app = (ApplicationManager) getApplication();
        java.util.List<ProjectComponentSetting<?>> settings;
        synchronized (app) {
            if (app.disposed || app.workspaceSettings.isEmpty()) return;
            settings = java.util.List.copyOf(app.workspaceSettings);
        }
        for (var setting : settings) {
            if (project.isDisposed()) return;
            if (!setting.belongsTo(project)) continue;
            try { setting.reconcile(); }
            catch (Exception | LinkageError failure) {
                setting.abandonReconciliation();
                System.err.println("Could not reconcile a plugin workspace selection (" + failure.getClass().getSimpleName() + ")");
            }
        }
    }

    public static void saveProjectSettings(Project project) {
        Objects.requireNonNull(project);
        var app = (ApplicationManager) getApplication();
        List<ProjectComponentSetting<?>> settings;
        List<ScalarComponentSetting<?>> booleans;
        synchronized (app) {
            if (project.isDisposed() || app.disposed)
                throw new IllegalStateException("Project settings belong to a disposed application");
            settings = app.workspaceSettings.stream().filter(setting -> setting.belongsTo(project)).toList();
            booleans = List.copyOf(app.workspaceBooleans.getOrDefault(project, List.of()));
        }
        try {
            for (var setting : settings) setting.save();
            for (var setting : booleans) setting.save();
        } catch (ReflectiveOperationException | java.io.IOException | com.intellij.openapi.options.ConfigurationException failure) {
            throw new IllegalStateException("Could not save project settings", failure);
        }
    }

    public static void closeProjectWorkspace(ClassLoader loader, Project project) {
        ApplicationManager app;
        synchronized (ApplicationManager.class) { app = apps.get(loader); }
        if (app == null) return;
        List<ProjectComponentSetting<?>> settings;
        List<ScalarComponentSetting<?>> booleans;
        synchronized (app) {
            settings = app.workspaceSettings.stream().filter(setting -> setting.belongsTo(project)).toList();
            app.workspaceSettings.removeIf(setting -> setting.belongsTo(project));
            booleans = app.workspaceBooleans.remove(project);
        }
        settings.forEach(ApplicationManager::saveWorkspaceComponent);
        if (booleans != null) booleans.forEach(ApplicationManager::saveWorkspacePreference);
    }

    private static void saveWorkspaceComponent(ProjectComponentSetting<?> setting) {
        try { setting.save(); }
        catch (Exception | LinkageError failure) {
            System.err.println("Could not save a plugin workspace component (" + failure.getClass().getSimpleName() + ")");
        }
    }

    private static void saveWorkspacePreference(ScalarComponentSetting<?> setting) {
        try { setting.save(); }
        catch (Exception | LinkageError failure) {
            System.err.println("Could not save a plugin workspace preference (" + failure.getClass().getSimpleName() + ")");
        }
    }

    @Override public void saveSettings() {
        if (isDisposed()) throw new IllegalStateException("The application is disposed");
        try {
            saveComponentSettings();
        } catch (com.intellij.openapi.options.ConfigurationException failure) {
            throw new IllegalStateException("Could not save application settings", failure);
        }
    }

    public synchronized void saveComponentSettings() throws com.intellij.openapi.options.ConfigurationException {
        for (var setting : componentSettings) setting.save();
    }
    private final com.intellij.util.messages.MessageBus bus = com.intellij.util.messages.MessageBus.create();
    public com.intellij.util.messages.MessageBus getMessageBus() { return bus; }
    /** Bridge Swing look-and-feel changes to the applications that were live when Swing reported them. */
    public static void notifyLookAndFeelChanged(com.intellij.ide.ui.LafManager source) {
        List<WeakReference<ApplicationManager>> recipients;
        synchronized (ApplicationManager.class) {
            recipients = apps.values().stream().map(WeakReference::new).toList();
        }
        Runnable publish = () -> {
            for (var recipient : recipients) {
                var app = recipient.get();
                if (app == null || app.disposed) continue;
                var owner = app.ownerLoader.get();
                if (owner == null || potpourri.WindowPool.isWindowDisposed(owner)) continue;
                try {
                    runWithOwner(owner, () -> app.bus.syncPublisher(com.intellij.ide.ui.LafManagerListener.TOPIC)
                            .lookAndFeelChanged(source));
                } catch (RuntimeException | LinkageError failure) {
                    System.err.println("Could not notify a look-and-feel listener (" +
                            failure.getClass().getSimpleName() + ")");
                }
            }
        };
        if (javax.swing.SwingUtilities.isEventDispatchThread()) publish.run();
        else javax.swing.SwingUtilities.invokeLater(publish);
    }

    private final Map<Project, com.intellij.openapi.util.UserDataHolderBase> projectData = new IdentityHashMap<>();
    public static com.intellij.openapi.util.UserDataHolderBase projectData(Project project) {
        var app = (ApplicationManager)getApplication();
        synchronized (app) {
            return app.projectData.computeIfAbsent(project, ignored -> new com.intellij.openapi.util.UserDataHolderBase());
        }
    }

    private final Map<Project, com.intellij.util.messages.MessageBus> projectBuses = new IdentityHashMap<>();

    private static final class RetiredProjectBus {
        static final com.intellij.util.messages.MessageBus INSTANCE = com.intellij.util.messages.MessageBus.create();
        static { INSTANCE.dispose(); }
    }

    public static com.intellij.util.messages.MessageBus projectBus(Project project) {
        if (project.isDisposed()) return RetiredProjectBus.INSTANCE;
        var app = (ApplicationManager) getApplication();
        synchronized (app) {
            if (project.isDisposed()) return RetiredProjectBus.INSTANCE;
            return app.projectBuses.computeIfAbsent(project, ignored ->
                com.intellij.util.messages.MessageBus.createChild(app.bus, topic -> app.listeners(topic, project),
                        () -> !project.isDisposed()));
        }
    }

    public static void disposeProjectBus(ClassLoader loader, Project project) {
        ApplicationManager app;
        synchronized (ApplicationManager.class) { app = apps.get(loader); }
        if (app == null) return;
        com.intellij.util.messages.MessageBus bus;
        synchronized (app) { bus = app.projectBuses.remove(project); }
        if (bus != null) bus.dispose();
    }

    private synchronized java.util.List<Object> listeners(Class<?> topic, Project project) {
        if (disposed || project != null && project.isDisposed()) return java.util.List.of();
        String prefix = "@projectListener:" + topic.getName() + ":";
        var declared = new java.util.ArrayList<Object>();
        for (var entry : java.util.List.copyOf(bindings.entrySet())) {
            if (!entry.getKey().startsWith(prefix)) continue;
            try {
                var implementation = Class.forName(entry.getValue(), false, serviceClassLoader()).asSubclass(topic);
                var cache = projectServices.computeIfAbsent(project, ignored -> new HashMap<>());
                var listener = service(implementation, project, cache);
                if (listener != null) declared.add(listener);
            } catch (ClassNotFoundException | RuntimeException | LinkageError failure) {
                com.intellij.openapi.diagnostic.Logger.getInstance(ApplicationManager.class).error(failure);
            }
        }
        return java.util.List.copyOf(declared);
    }

    private final Map<Project, Map<Class<?>, Object>> projectServices = new IdentityHashMap<>();

    private final Map<Module, Map<Class<?>, Object>> moduleServices = new IdentityHashMap<>();

    public static <T> T moduleService(Class<T> type, Module module) {
        var app = (ApplicationManager) getApplication();
        synchronized (app) {
            var cache = app.moduleServices.computeIfAbsent(module, ignored -> new HashMap<>());
            return app.service(type, module.getProject(), module, cache);
        }
    }

    public static <T> T projectService(Class<T> type, Project project) {
        var app = (ApplicationManager)getApplication();
        synchronized (app) {
            var cache = app.projectServices.computeIfAbsent(project, ignored -> new HashMap<>());
            return app.service(type, project, cache);
        }
    }

    public static <T> T projectServiceIfCreated(Class<T> type, Project project) {
        var loader = potpourri.WindowPool.pluginCallerLoader();
        ApplicationManager app;
        synchronized (ApplicationManager.class) {
            app = apps.get(loader);
        }
        if (app == null) return null;
        synchronized (app) {
            var cache = app.projectServices.get(project);
            if (cache == null) return null;
            var value = cache.get(type);
            if (value == null && type == com.intellij.ide.startup.StartupManagerEx.class)
                value = cache.get(com.intellij.openapi.startup.StartupManager.class);
            if (value instanceof com.intellij.ide.startup.StartupManagerEx.Local manager && manager.isRetired()) return null;
            return type.cast(value);
        }
    }

    private static <T> Constructor<T> constructor(Class<T> type, Class<?>... parameters)
            throws ReflectiveOperationException {
        var result = type.getDeclaredConstructor(parameters);
        if (!result.canAccess(null) && !result.trySetAccessible()) throw new IllegalAccessException(type.getName());
        return result;
    }

    private final Map<String, String> bindings = new java.util.LinkedHashMap<>();

    public String declaredValue(String key) { return bindings.get(key); }

    public List<String> declaredImplementations(String prefix) {
        return bindings.entrySet().stream().filter(entry -> entry.getKey().startsWith(prefix))
                .map(Map.Entry::getValue).distinct().toList();
    }

    public static String declaredValueForCaller(String key) {
        return declaredValueForLoader(potpourri.WindowPool.pluginCallerLoader(), key);
    }

    public static synchronized String declaredValueForLoader(ClassLoader loader, String key) {
        var app = apps.get(loader);
        return app == null ? null : app.declaredValue(key);
    }

    public static synchronized void bindService(ClassLoader loader, String key, String implementation) {
        applicationFor(loader).bindings.put(key, implementation);
    }

    private boolean descriptorActions;

    /** Editors and plain actions can request declared groups before a tool window exists. */
    public static void bindActionDescriptor(ClassLoader loader) {
        ApplicationManager app;
        synchronized (ApplicationManager.class) {
            app = applicationFor(loader);
        }
        com.intellij.openapi.actionSystem.ex.ActionManagerEx manager;
        synchronized (app) {
            if (app.disposed || app.disposingServices) return;
            app.descriptorActions = true;
            manager = app.getServiceIfCreated(com.intellij.openapi.actionSystem.ex.ActionManagerEx.class);
        }
        // Avoid holding the service lock while acquiring the action manager lock.
        if (manager != null) manager.attachWindowLoader(loader);
    }

    private volatile Object scope;
    public static synchronized Application getApplication() {
        return applicationFor(potpourri.WindowPool.pluginCallerLoader());
    }

    /** Bind the actual window project to its application, independent of the protocol thread context. */
    public static com.intellij.openapi.project.ProjectManager.Registration registerOpenProject(ClassLoader owner,
                                                                                              Project project) {
        ApplicationManager app;
        synchronized (ApplicationManager.class) {
            app = applicationFor(owner);
        }
        return app.getService(com.intellij.openapi.project.ProjectManager.class).registerOpenProject(project);
    }

    // Existing services remain accessible during their bounded disposal. Once the application
    // has been released, a callback carrying its old window loader cannot create another one.
    private static ApplicationManager applicationFor(ClassLoader loader) {
        return apps.computeIfAbsent(loader, owner -> {
            if (potpourri.WindowPool.isWindowDisposed(owner))
                throw new com.intellij.openapi.progress.ProcessCanceledException();
            return new ApplicationManager(owner);
        });
    }

    static synchronized Application applicationForDeferredCallback(ClassLoader caller) {
        if (potpourri.WindowPool.isWindowDisposed(caller)) return null;
        return applicationFor(caller);
    }

    public synchronized kotlinx.coroutines.CoroutineScope actionCoroutineScope() {
        var owner = ownerLoader.get();
        if (owner == null || disposed || disposingServices || potpourri.WindowPool.isWindowDisposed(owner))
            throw new ProcessCanceledException();
        try {
            return (kotlinx.coroutines.CoroutineScope) scope(owner);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot create the action coroutine scope", failure);
        }
    }

    private synchronized Object scope(ClassLoader serviceLoader) throws ReflectiveOperationException {
        if (scope == null) {
            // A service may be defined by the bridge while its owning application belongs to a plugin window.
            var owner = ownerLoader.get();
            var runtimeLoader = owner == null ? serviceLoader : owner;
            var context = runtimeLoader.loadClass("kotlin.coroutines.CoroutineContext");
            // A failed service operation must not cancel other actions in this window.
            var supervisor = runtimeLoader.loadClass("kotlinx.coroutines.SupervisorKt")
                    .getMethod("SupervisorJob", runtimeLoader.loadClass("kotlinx.coroutines.Job"))
                    .invoke(null, new Object[]{null});
            Object windowContext = new PluginLoaderContext(owner, potpourri.WindowPool.windowDisposer(owner));
            Object supervised = context.getMethod("plus", context).invoke(windowContext, supervisor);
            scope = new ServiceCoroutineScope(this, supervised);
        }
        return scope;
    }

    public synchronized <T> T getService(Class<T> type) {
        if (type == com.intellij.ide.RecentProjectsManager.class) {
            return type.cast(getService(com.intellij.ide.RecentProjectsManagerBase.class));
        }
        return service(type, null, services);
    }

    @Override public synchronized <T> T getServiceIfCreated(Class<T> type) {
        if (type == com.intellij.ide.RecentProjectsManager.class) {
            return type.cast(services.get(com.intellij.ide.RecentProjectsManagerBase.class));
        }
        return type.cast(services.get(type));
    }

    private ClassLoader serviceClassLoader() {
        var loader = ownerLoader.get();
        if (loader == null) throw new IllegalStateException("The owning application class loader is unavailable");
        return loader;
    }

    private <T> T service(Class<T> type, Project project, Map<Class<?>, Object> cache) {
        return service(type, project, null, cache);
    }

    private <T> T service(Class<T> type, Project project, Module module, Map<Class<?>, Object> cache) {
        String scope = module != null ? "@moduleService:" : project != null ? "@projectService:" : "@applicationService:";
        String key = scope + type.getName();
        String implementation = bindings.get(key);
        if (implementation == null && project != null && module == null) {
            if (type == com.intellij.ide.startup.StartupManagerEx.class)
                return type.cast(service(com.intellij.openapi.startup.StartupManager.class, project, cache));
            if (type == com.intellij.openapi.startup.StartupManager.class) {
                if (cache.get(type) instanceof com.intellij.ide.startup.StartupManagerEx.Local manager && manager.isRetired())
                    cache.remove(type);
                implementation = com.intellij.ide.startup.StartupManagerEx.Local.class.getName();
            }
        }
        if (implementation == null && project == null && module == null) {
            if (type == com.intellij.platform.rpc.RemoteApiProviderService.class)
                implementation = com.intellij.platform.rpc.RemoteApiProviderService.Local.class.getName();
            else if (type == com.intellij.openapi.wm.IdeFocusManager.class)
                implementation = potpourri.WorkerFocus.class.getName();
            else if (type == com.intellij.openapi.wm.WindowManager.class)
                implementation = com.intellij.openapi.wm.WindowManager.Local.class.getName();
            else if (type == com.intellij.ide.DataManager.class)
                implementation = com.intellij.ide.DataManager.Local.class.getName();
            else if (type == com.intellij.platform.ide.productMode.IdeProductMode.class) {
                if (disposed || disposingServices) throw new IllegalStateException("Product mode service is disposed");
                return type.cast(cache.computeIfAbsent(type, ignored ->
                        com.intellij.platform.ide.productMode.IdeProductMode.getInstance()));
            }
        }
        if (implementation == null && module == null)
            implementation = potpourri.PlatformLibrary.service(project != null, type.getName());
        // An optional module can leave its service without an implementation. Callers expect null then.
        if (implementation == null && java.lang.reflect.Modifier.isAbstract(type.getModifiers())) return null;
        if (cache.containsKey(type)) {
            if (cache.get(type) == null) throw new IllegalStateException("Circular service initialization: " + type.getName());
            return type.cast(cache.get(type));
        }
        if (disposed || disposingServices)
            throw new IllegalStateException("Cannot create a service while disposing: " + type.getName());
        var loader = serviceClassLoader();
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        cache.put(type, null);
        try {
            if (previous != loader) thread.setContextClassLoader(loader);
            Class<? extends T> concrete = implementation == null || implementation.equals(type.getName())
                    ? type : Class.forName(implementation, false, loader).asSubclass(type);
            T value;
            if (module != null) {
                try {
                    value = constructor(concrete, Module.class).newInstance(module);
                } catch (NoSuchMethodException absent) {
                    value = createService(concrete, project);
                }
            } else {
                value = createService(concrete, project, project != null);
            }
            if (descriptorActions && project == null && module == null
                    && value instanceof com.intellij.openapi.actionSystem.ex.ActionManagerEx manager) {
                manager.attachWindowLoader(loader);
            }
            if (module == null && value instanceof com.intellij.openapi.components.PersistentStateComponent<?> component) {
                if (project == null) {
                    componentSettings.addAll(ScalarComponentSetting.open(component));
                } else if (!project.isDisposed()) {
                    var slot = ProjectComponentSetting.workspaceSlot(project, component.getClass());
                    if (slot != null) {
                        var setting = ProjectComponentSetting.open(project, component, slot);
                        if (setting != null) workspaceSettings.add(setting);
                        else workspaceBooleans.computeIfAbsent(project, ignored -> new java.util.ArrayList<>())
                                .addAll(ScalarComponentSetting.openWorkspace(component, slot));
                    }
                }
            }
            cache.put(type, value);
            return value;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create service " + type.getName(), error);
        } finally {
            try {
                if (previous != loader) thread.setContextClassLoader(previous);
            } finally {
                cache.remove(type, null);
            }
        }
    }

    public static <T> T createExtension(Class<T> type) throws ReflectiveOperationException {
        var app = (ApplicationManager) getApplication();
        return app.createService(type, null);
    }

    public static <T> T createExtension(Class<T> type, Project project) throws ReflectiveOperationException {
        var app = (ApplicationManager) getApplication();
        return app.createService(type, project);
    }

    private <T> T createService(Class<T> type, Project project) throws ReflectiveOperationException {
        return createService(type, project, false);
    }

    private <T> T createService(Class<T> type, Project project, boolean projectService) throws ReflectiveOperationException {
        if (project != null) {
            try {
                return constructor(type, Project.class).newInstance(project);
            } catch (NoSuchMethodException absent) {
                // A project service may also declare a parameterless constructor.
            }
        }
        try {
            return constructor(type).newInstance();
        } catch (NoSuchMethodException absent) {
            var loader = type.getClassLoader();
            if (loader == null) throw absent;
            for (var candidate : type.getDeclaredConstructors()) {
                var parameters = candidate.getParameterTypes();
                if (parameters.length == 0 || !parameters[parameters.length - 1].getName()
                        .equals("kotlinx.coroutines.CoroutineScope")) continue;
                if (project != null && parameters.length == 2 && parameters[0] == Project.class) {
                    var windowOwner = projectService ? potpourri.WindowPool.windowOwnerOf(ownerLoader.get()) : null;
                    if (windowOwner != null && !project.isDefault()) {
                        if (potpourri.WindowPool.windowProjectOf(windowOwner) != project)
                            throw new com.intellij.openapi.progress.ProcessCanceledException();
                        return ((ServiceCoroutineScope) scope(loader)).constructProjectService(
                                constructor(type, parameters), project);
                    }
                    return constructor(type, parameters).newInstance(project, scope(loader));
                }
                if (parameters.length == 1) return constructor(type, parameters).newInstance(scope(loader));
            }
            throw absent;
        }
    }

    public static kotlinx.coroutines.Job launchWindowObservation(
            Project project, kotlin.jvm.functions.Function2<? super kotlinx.coroutines.CoroutineScope,
                    ? super kotlin.coroutines.Continuation<? super kotlin.Unit>, ?> collect) {
        var owner = potpourri.WindowPool.callerWindowOwner();
        if (project == null || project.isDisposed() || owner == null
                || potpourri.WindowPool.windowProjectOf(owner) != project)
            throw new com.intellij.openapi.progress.ProcessCanceledException();
        ApplicationManager app;
        synchronized (ApplicationManager.class) { app = apps.get(owner); }
        if (app == null) throw new com.intellij.openapi.progress.ProcessCanceledException();
        ServiceCoroutineScope windowScope;
        synchronized (app) {
            if (app.disposed || app.disposingServices || project.isDisposed())
                throw new com.intellij.openapi.progress.ProcessCanceledException();
            try {
                windowScope = (ServiceCoroutineScope) app.scope(owner);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot create the window observation scope", failure);
            }
        }
        return windowScope.launchObservation(collect);
    }

    public static CompletableFuture<Void> disposeWindowResources(ClassLoader loader, Runnable dispose) {
        ApplicationManager app;
        synchronized (ApplicationManager.class) { app = apps.get(loader); }
        if (app == null) {
            dispose.run();
            return CompletableFuture.completedFuture(null);
        }
        Runnable disposal = () -> {
            try { dispose.run(); }
            finally { app.disposeInitializedServices(); }
        };
        if (app.scope instanceof ServiceCoroutineScope coroutineScope)
            return coroutineScope.disposeResources(disposal, app::executorTermination);

        Throwable failure = null;
        try { disposal.run(); }
        catch (RuntimeException | LinkageError error) { failure = error; }
        return awaitWindowDisposal(app.executorTermination(), failure, () -> {});
    }

    private CompletableFuture<Void> executorTermination() {
        var executor = getServiceIfCreated(AppExecutorUtil.PluginExecutor.class);
        return executor == null ? CompletableFuture.completedFuture(null) : executor.termination();
    }

    static CompletableFuture<Void> awaitWindowDisposal(CompletableFuture<Void> drained, Throwable failure,
                                                        Runnable cancelCleanup) {
        return drained.orTimeout(3, TimeUnit.SECONDS).handle((done, deadline) -> {
            if (deadline != null) cancelCleanup.run();
            if (failure != null) throw new CompletionException(failure);
            return null;
        });
    }

    public static synchronized void release(ClassLoader loader) {
        var app = apps.get(loader);
        if (app == null || app.disposed) return;
        app.disposed = true;
        try {
            app.workspaceSettings.forEach(ApplicationManager::saveWorkspaceComponent);
            app.workspaceSettings.clear();
            app.workspaceBooleans.values().forEach(settings ->
                    settings.forEach(ApplicationManager::saveWorkspacePreference));
            app.workspaceBooleans.clear();
            app.bus.dispose();
            app.projectBuses.values().forEach(com.intellij.util.messages.MessageBus::dispose);
            try {
                if (app.scope != null) {
                    loader.loadClass("kotlinx.coroutines.CoroutineScopeKt").getMethod("cancel",
                        loader.loadClass("kotlinx.coroutines.CoroutineScope"), java.util.concurrent.CancellationException.class)
                        .invoke(null, app.scope, null);
                }
            } catch (ReflectiveOperationException | LinkageError error) { System.err.println(error); }
            app.disposeInitializedServices();
            app.moduleServices.clear();
            app.projectServices.clear();
            app.projectData.clear();
            app.projectBuses.clear();
            app.services.clear();
            app.componentSettings.clear();
            app.clearUserData();
        } finally {
            apps.remove(loader);
        }
    }

    private void disposeInitializedServices() {
        List<Object> modules;
        List<Object> project;
        List<Object> application;
        synchronized (this) {
            if (disposingServices) return;
            disposingServices = true;
            modules = moduleServices.values().stream().flatMap(cache -> cache.values().stream()).toList();
            project = projectServices.values().stream().flatMap(cache -> cache.values().stream()).toList();
            application = new java.util.ArrayList<>(services.values());
        }
        // Keep initialized dependencies reachable until asynchronous cleanup finishes.
        disposeServices(modules);
        disposeServices(project);
        disposeServices(application);
    }

    private static void disposeServices(List<Object> services) {
        for (Object value : services) if (value instanceof com.intellij.openapi.Disposable resource) {
            com.intellij.openapi.util.Disposer.dispose(resource);
        }
    }
}
