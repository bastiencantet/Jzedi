package potpourri;

import com.intellij.execution.services.ServiceViewContributor;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.platform.rpc.RemoteApiProviderService;
import javax.swing.SwingUtilities;
import java.io.*;
import java.lang.ref.Reference;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.CodeSource;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/** One Swing event thread, with a separate loader and component tree per window. */
public final class WindowPool implements AutoCloseable {
    private static final boolean LIFECYCLE_DIAGNOSTICS = Boolean.getBoolean("potpourri.window.lifecycleDiagnostics");
    private static final java.util.concurrent.atomic.AtomicInteger LIFECYCLE_MARKERS =
            new java.util.concurrent.atomic.AtomicInteger();

    private static void lifecycleMarker(String phase, long key) {
        if (LIFECYCLE_DIAGNOSTICS && LIFECYCLE_MARKERS.getAndUpdate(value -> Math.min(64, value + 1)) < 64)
            System.err.println("POTPOURRI_WINDOW_MILESTONE " + phase + " " + key);
    }

    // The window worker owns one default handler. Keep diagnostics on the loader itself,
    // never on the shared dispatcher thread or in a global registry of plugins.
    private static final class WindowLoader extends PluginClassLoader
            implements com.intellij.ide.plugins.cl.PluginAwareClassLoader {
        static { registerAsParallelCapable(); }
        private String pending;
        private volatile boolean closed;
        private final Disposer disposer = new Disposer();
        private volatile WindowHost host;
        private java.util.Set<String> backendRpcProviders = java.util.Set.of();
        private volatile List<ServiceViewContributor<?>> contributors = List.of();
        private final java.util.concurrent.atomic.AtomicBoolean uiChanged = new java.util.concurrent.atomic.AtomicBoolean();


        private final com.intellij.openapi.extensions.PluginDescriptor descriptor;
        private final CatalogLoader catalog;
        private final List<RetiredWindowArchives.Archive> retiredArchives;

        WindowLoader(URL[] urls, URL[] catalogUrls, Path pluginPath,
                     List<RetiredWindowArchives.Archive> retiredArchives, RetiredWindowArchives archiveStore) {
            super(urls, PluginClassLoader.below(urls, pluginPath), WindowPool.class.getClassLoader());
            catalog = catalogUrls.length == 0 ? null : new CatalogLoader(this, catalogUrls);
            descriptor = () -> pluginPath;
            this.retiredArchives = retiredArchives;
            if (!retiredArchives.isEmpty()) archiveStore.attach(this, retiredArchives);
        }

        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            try { return super.findClass(name); }
            catch (ClassNotFoundException absent) {
                if (closed) {
                    var type = findRetiredClass(name);
                    if (type != null) return type;
                }
                if (catalog == null) throw absent;
                return catalog.findCatalogClass(name);
            }
        }

        @Override protected boolean hasPrimaryClass(String entry) {
            if (!closed || retiredArchives.isEmpty()) return super.hasPrimaryClass(entry);
            try {
                for (var archive : retiredArchives)
                    if (archive.contains(entry)) return archive.primary();
                return false;
            } catch (IOException failure) {
                throw new UncheckedIOException("Cannot identify the retired window class source", failure);
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        private Class<?> findRetiredClass(String name) throws ClassNotFoundException {
            String entry = name.replace('.', '/') + ".class";
            try {
                for (var archive : retiredArchives) {
                    var type = archive.read(entry);
                    if (type == null) continue;
                    int split = name.lastIndexOf('.');
                    if (split >= 0) ensureRetiredPackage(name.substring(0, split), type.manifest(), archive.original());
                    return defineClass(name, type.bytes(), 0, type.bytes().length,
                                       new CodeSource(archive.original(), type.signers()));
                }
                return null;
            } catch (IOException failure) {
                throw new ClassNotFoundException(name, failure);
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        private void ensureRetiredPackage(String name, Manifest manifest, URL source) {
            Package type = getDefinedPackage(name);
            if (type == null) {
                try {
                    if (manifest == null) definePackage(name, null, null, null, null, null, null, null);
                    else definePackage(name, manifest, source);
                    return;
                } catch (IllegalArgumentException alreadyDefined) {
                    type = getDefinedPackage(name);
                    if (type == null) throw alreadyDefined;
                }
            }
            var attributes = manifest == null ? null : manifest.getAttributes(name.replace('.', '/') + "/");
            String sealed = attributes == null ? null : attributes.getValue(Attributes.Name.SEALED);
            if (sealed == null && manifest != null) sealed = manifest.getMainAttributes().getValue(Attributes.Name.SEALED);
            if (type.isSealed() ? !type.isSealed(source) : "true".equalsIgnoreCase(sealed))
                throw new SecurityException("Sealing violation: " + name);
        }

        @Override public URL findResource(String name) {
            URL resource = super.findResource(name);
            return resource == null && catalog != null ? catalog.findResource(name) : resource;
        }

        @Override public Enumeration<URL> findResources(String name) throws IOException {
            var resources = super.findResources(name);
            if (catalog == null) return resources;
            var ordered = new LinkedHashSet<>(Collections.list(resources));
            ordered.addAll(Collections.list(catalog.findResources(name)));
            return Collections.enumeration(ordered);
        }

        @Override public com.intellij.openapi.extensions.PluginDescriptor getPluginDescriptor() {
            return descriptor;
        }

        synchronized void report(String prefix, String message) {
            if (closed || pending != null) return;
            pending = prefix + message.substring(0, Math.min(1024, message.length()));
        }

        synchronized boolean hasError() { return pending != null; }

        synchronized String takeError() {
            String result = pending;
            pending = null;
            return result;
        }

        @Override public void close() throws IOException {
            synchronized (this) {
                closed = true;
                contributors = List.of();
                pending = null;
                host = null;
            }
            super.close();
        }
    }

    /**
     * Libraries can have detached shutdown work that is not a child of the host's window job.
     * Their bytecode is defined per window, but their immutable backing archives live in worker
     * scratch and remain readable after the plugin archive stops accepting new lookups.
     */
    private static final class CatalogLoader extends URLClassLoader {
        static { registerAsParallelCapable(); }
        private final WindowLoader window;

        CatalogLoader(WindowLoader window, URL[] archives) {
            super(archives, WindowPool.class.getClassLoader());
            this.window = window;
        }

        Class<?> findCatalogClass(String name) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                return loaded == null ? findClass(name) : loaded;
            }
        }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            // Keep the host and the window's plugin and providers ahead of fallback libraries.
            return window.loadClass(name, resolve);
        }

        @Override public URL getResource(String name) { return window.getResource(name); }

        @Override public Enumeration<URL> getResources(String name) throws IOException {
            return window.getResources(name);
        }
    }

    private record WindowLibraries(URL[] plugin, URL[] catalog, List<RetiredWindowArchives.Archive> retired) {}

    private final RetiredWindowArchives retiredWindowArchives = new RetiredWindowArchives();
    private Path workerCatalog;
    private WindowLibraries windowLibraries(URL[] archives, Path distribution, boolean services) throws IOException {
        var plugin = new ArrayList<URL>(archives.length);
        var catalog = new ArrayList<URL>();
        var retired = new ArrayList<RetiredWindowArchives.Archive>();
        Path staging = distribution == null || distribution.getParent() == null
                ? null : distribution.getParent().getParent();
        Path catalogRoot = staging == null ? null : staging.resolve("catalog-runtime");
        try {
            for (URL archive : archives) {
                Path path = Path.of(java.net.URI.create(archive.toExternalForm())).normalize();
                if (catalogRoot == null || !catalogRoot.equals(path.getParent())) {
                    plugin.add(archive);
                    if (distribution != null && services)
                        retired.add(retiredWindowArchives.snapshot(archive, path, path.startsWith(distribution)));
                    continue;
                }
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Invalid catalog archive");
                if (workerCatalog == null) {
                    workerCatalog = Files.createTempDirectory(Path.of(System.getProperty("java.io.tmpdir")),
                                                              "potpourri-window-catalog-");
                }
                Path copy = workerCatalog.resolve(path.getFileName());
                if (Files.notExists(copy, LinkOption.NOFOLLOW_LINKS)) {
                    Path pending = Files.createTempFile(workerCatalog, "catalog-", ".pending");
                    try {
                        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                            Files.copy(input, pending, StandardCopyOption.REPLACE_EXISTING);
                        }
                        Files.move(pending, copy, StandardCopyOption.ATOMIC_MOVE);
                    } finally {
                        Files.deleteIfExists(pending);
                    }
                } else if (!Files.isRegularFile(copy, LinkOption.NOFOLLOW_LINKS)
                        || Files.mismatch(path, copy) != -1) {
                    throw new IOException("Catalog archive changed in the running worker");
                }
                catalog.add(copy.toUri().toURL());
            }
        } catch (IOException | RuntimeException failure) {
            retiredWindowArchives.release(retired);
            throw failure;
        }
        return new WindowLibraries(plugin.toArray(URL[]::new), catalog.toArray(URL[]::new), List.copyOf(retired));
    }

    private final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    private final Thread.UncaughtExceptionHandler handler = (thread, failure) -> {
        try {
            if (thread.getContextClassLoader() instanceof WindowLoader loader)
                loader.report("Background task failed: ", describe(failure));
        } finally {
            if (previous != null) previous.uncaughtException(thread, failure);
            else if (!(failure instanceof ThreadDeath)) failure.printStackTrace(System.err);
        }
    };

    private static String describe(Throwable failure) {
        // Exception formatting runs outside the loader lock.
        for (int i = 0; i < 16 && failure.getCause() != null; i++) failure = failure.getCause();
        return failure.toString();
    }

    private static final StackWalker CALLERS = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    public static ClassLoader pluginCallerLoader() {
        var context = Thread.currentThread().getContextClassLoader();
        if (context instanceof WindowLoader) return context;
        return CALLERS.walk(frames -> frames.map(frame -> frame.getDeclaringClass().getClassLoader())
            .filter(WindowLoader.class::isInstance).findFirst().orElse(context));
    }

    public static ClassLoader callerWindowOwner() {
        var owner = windowOwnerOf(Thread.currentThread().getContextClassLoader());
        if (owner != null) return owner;
        return CALLERS.walk(frames -> frames.map(frame -> windowOwnerOf(frame.getDeclaringClass().getClassLoader()))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null));
    }

    public static ClassLoader windowOwnerOf(ClassLoader loader) {
        if (loader instanceof CatalogLoader catalog) return catalog.window;
        return loader instanceof WindowLoader ? loader : null;
    }

    public static Disposer windowDisposer(ClassLoader caller) {
        return caller instanceof WindowLoader loader ? loader.disposer : null;
    }

    public static boolean approvesBackendProvider(ClassLoader owner, Class<?> provider) {
        return owner instanceof WindowLoader loader && loader.backendRpcProviders.contains(provider.getName());
    }

    public static boolean isWindowDisposed(ClassLoader caller) {
        if (!(caller instanceof WindowLoader loader)) return false;
        var host = loader.host;
        return host == null || host.isDisposed();
    }

    public static boolean isHostedProject(com.intellij.openapi.project.Project project) {
        return project instanceof WindowProject;
    }

    public static com.intellij.openapi.project.Project currentWindowProject() {
        if (!(pluginCallerLoader() instanceof WindowLoader loader)) return null;
        var host = loader.host;
        return host == null || host.isDisposed() ? null : host.getProject();
    }

    public static com.intellij.openapi.project.Project windowProjectOf(ClassLoader caller) {
        if (!(windowOwnerOf(caller) instanceof WindowLoader loader)) return null;
        var host = loader.host;
        return host == null || host.isDisposed() ? null : host.getProject();
    }

    public static com.intellij.util.ui.UiScopeKt.Projection currentUiProjection() {
        if (!(pluginCallerLoader() instanceof WindowLoader loader)) return null;
        return loader.host == null ? null : loader.host.uiProjection;
    }

    static boolean permitsDiskSnapshot(com.intellij.openapi.project.Project project) {
        if (!(pluginCallerLoader() instanceof WindowLoader loader)) return true;
        var host = loader.host;
        return host != null && !host.isDisposed() && host.getProject() == project;
    }

    public static boolean deferSettingsFileChoice(com.intellij.openapi.fileChooser.FileChooserDescriptor descriptor,
            com.intellij.openapi.project.Project project,
            com.intellij.util.Consumer<? super List<com.intellij.openapi.vfs.VirtualFile>> callback) {
        var host = WindowHost.activeDialogHost();
        return host != null && currentWindowProject() == project && project != null
                && host.deferSettingsFileChoice(descriptor, project, callback);
    }

    public static boolean confirmInWindow(String title, String message) {
        return confirmInWindow(title, message, "Yes", "No");
    }

    public static boolean confirmInWindow(String title, String message, String acceptText, String cancelText) {
        if (!(pluginCallerLoader() instanceof WindowLoader loader))
            throw new IllegalStateException("No plugin window for the confirmation");
        var window = loader.host;
        return window != null && window.awaitConfirmation(title, message, acceptText, cancelText);
    }

    static WindowHost callerWindowHost() {
        return pluginCallerLoader() instanceof WindowLoader loader ? loader.host : null;
    }

    static WindowHost dialogHost(com.intellij.openapi.project.Project project) {
        if (project == null || !SwingUtilities.isEventDispatchThread()) return null;
        WindowHost host = callerWindowHost();
        return host != null && !host.isDisposed() && project == host.getProject() ? host : null;
    }

    public static String inputInWindow(String title, String message, String initialValue,
                                       com.intellij.openapi.ui.InputValidator validator) {
        return inputInWindow(null, title, message, initialValue, validator);
    }

    public static String inputInWindow(com.intellij.openapi.project.Project project, String title, String message,
                                       String initialValue, com.intellij.openapi.ui.InputValidator validator) {
        if (!(pluginCallerLoader() instanceof WindowLoader loader))
            throw new IllegalStateException("No plugin window for the input dialog");
        var window = loader.host;
        if (window == null || window.isDisposed() || project != null && project.isDisposed()) return null;
        if (project != null && project != window.getProject())
            throw new IllegalArgumentException("Dialog belongs to a different project");
        return window.awaitInput(title, message, initialValue, validator);
    }

    public static boolean awaitModalProgress(com.intellij.openapi.project.Project project,
            CompletableFuture<?> completion, com.intellij.openapi.progress.ProgressIndicator indicator) {
        WindowHost host = pluginCallerLoader() instanceof WindowLoader loader ? loader.host : null;
        return host != null && host.awaitModalProgress(project, completion, indicator);
    }

    public static Runnable trackProgress(com.intellij.openapi.project.Project project,
            com.intellij.openapi.progress.TaskInfo task, com.intellij.openapi.progress.ProgressIndicator indicator,
            Runnable onClose) {
        WindowHost host = callerWindowOwner() instanceof WindowLoader loader ? loader.host : null;
        return host == null ? () -> {} : host.trackProgress(project, task, indicator, onClose);
    }

    public static void showComparison(com.intellij.openapi.project.Project project, String title,
                                      String leftTitle, String leftText, String rightTitle, String rightText) {
        WindowHost host = pluginCallerLoader() instanceof WindowLoader loader ? loader.host : null;
        if (host == null || (project != null && project != host.getProject()))
            throw new IllegalStateException("File comparison requires its own tool window project");
        Runnable open = () -> {
            if (!host.isDisposed()) host.showComparison(title, leftTitle, leftText, rightTitle, rightText);
        };
        if (SwingUtilities.isEventDispatchThread()) open.run();
        else com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(open);
    }

    public static void publishNotification(com.intellij.openapi.project.Project project,
                                           com.intellij.notification.Notification notification) {
        WindowHost host = pluginCallerLoader() instanceof WindowLoader loader ? loader.host : null;
        if (host != null) {
            host.enqueueNotification(project, notification);
        } else {
            System.err.println(notification.getType() + ": " + notification.getTitle() + " " + notification.getContent());
        }
    }

    static void setServiceContributors(List<ServiceViewContributor<?>> contributors) {
        if (Thread.currentThread().getContextClassLoader() instanceof WindowLoader loader)
            loader.contributors = List.copyOf(contributors);
    }

    public static <T extends ServiceViewContributor<?>> T findServiceContributor(Class<T> type) {
        ClassLoader caller = type.getClassLoader();
        if (!(caller instanceof WindowLoader)) caller = Thread.currentThread().getContextClassLoader();
        if (caller instanceof WindowLoader loader) {
            for (var contributor : loader.contributors)
                if (type.isInstance(contributor)) return type.cast(contributor);
        }
        return null;
    }

    public static Runnable uiChangeNotifier() {
        if (Thread.currentThread().getContextClassLoader() instanceof WindowLoader loader)
            return () -> loader.uiChanged.set(true);
        return () -> {};
    }

    public static void reportLoggedError(String message, Throwable failure) {
        if (Thread.currentThread().getContextClassLoader() instanceof WindowLoader loader)
            loader.report("Plugin error: ", failure == null ? message : describe(failure));
    }

    WindowPool() {
        var thread = Thread.currentThread();
        var previousLoader = thread.getContextClassLoader();
        try {
            // Swing records the first context loader in its shared default editor-kit registry.
            thread.setContextClassLoader(WindowPool.class.getClassLoader());
            javax.swing.JEditorPane.getEditorKitClassNameForContentType("text/html");
        } finally {
            thread.setContextClassLoader(previousLoader);
        }
        Thread.setDefaultUncaughtExceptionHandler(handler);
    }

    @Override public void close() {
        try {
            for (Entry entry : windows.values()) {
                try { entry.close(); }
                catch (Exception | LinkageError failure) { failure.printStackTrace(System.err); }
            }
        } finally {
            windows.clear();
            if (Thread.getDefaultUncaughtExceptionHandler() == handler)
                Thread.setDefaultUncaughtExceptionHandler(previous);
        }
    }

    private static final int OPEN_WINDOW_WITH_LAYOUT = -8;
    static final int INVOKE_SERVICE_MENU = -9;
    static final int DISMISS_SERVICE_MENU = -10;
    private static final int PROBE_SERVICE_MENU = -11;
    private static final int PARK_WINDOW_PROJECTION = -12;
    private static final int RESTORE_WINDOW_PROJECTION = -13;
    private static final int SERVICE_MENU_CHANGES_PENDING = -14;
    static final int TABLE_ACTION = -15;
    static final int PROBE_BACKEND_CONTRACTS = -16;
    static final int ENABLE_SETTINGS_CHOICE = -17;
    static final int FINISH_SETTINGS_CHOICE = -18;
    static final int BACKEND_CONTRACT_PROTOCOL = 1;
    private static final int BACKEND_CONTRACT_MAGIC = 0x50505243;
    private static final int CHANGE_PATH_LIMIT = 1024;
    private static final int CHANGE_FRAME_LIMIT = 128 * 1024;
    private final HashMap<Long, WindowPool.Entry> windows = new HashMap<>();

    private static final class WindowProject extends com.intellij.openapi.util.UserDataHolderBase
            implements com.intellij.openapi.project.Project, com.intellij.openapi.util.CheckedDisposable {
        private final String name;
        private final String basePath;
        private final com.intellij.openapi.fileEditor.ex.FileEditorManagerEx editors =
                new com.intellij.openapi.fileEditor.ex.FileEditorManagerEx(this);
        private volatile List<Path> changedFiles = List.of();
        private final ChangeListManager changes = new ChangeListManager(() -> changedFiles);
        private volatile boolean disposed;

        WindowProject(String name, String basePath) {
            this.name = name;
            this.basePath = basePath;
        }
        @Override public <T> T getService(Class<T> type) {
            if (type == com.intellij.openapi.fileEditor.ex.FileEditorManagerEx.class) return type.cast(editors);
            if (type == ChangeListManager.class) return type.cast(changes);
            return com.intellij.openapi.project.Project.super.getService(type);
        }

        @Override public String getName() { return name; }
        @Override public String getBasePath() { return basePath; }
        @Override public boolean isDisposed() { return disposed; }
        @Override public void dispose() { disposed = true; }

        void releaseUserData() { clearUserData(); }
    }

    private static final class Entry implements Closeable {
        final long key;
        final WindowLoader loader;
        final WindowHost host;
        final WindowProject project;
        final com.intellij.openapi.project.ProjectManager.Registration openProject;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        private static String[] providers(DataInputStream input) throws IOException {
            int count = input.readInt();
            if (count < 0 || count > 64) throw new IOException("Invalid provider count");
            String[] classes = new String[count];
            for (int i = 0; i < count; i++) classes[i] = Bridge.string(input);
            return classes;
        }

        Entry(WindowPool pool, DataInputStream input, long key, int event) throws IOException {
            this.key = key;
            String projectName = Bridge.string(input);
            String basePath = null;
            String projectRoot = event == -1 ? "" : Bridge.string(input, 4096);
            if (event == -5 || !projectRoot.isEmpty()) {
                try {
                    var path = Path.of(projectRoot);
                    if (!path.isAbsolute()) throw new IOException("The project root must be absolute");
                    basePath = path.normalize().toString();
                } catch (java.nio.file.InvalidPathException failure) {
                    throw new IOException("Invalid project root", failure);
                }
            }
            project = new WindowProject(projectName, basePath);
            String name = Bridge.string(input);
            String[] services = providers(input);
            String[] servers = providers(input);
            String[][] extensions = Bridge.readBindings(input);
            var backendRpcProviders = java.util.Arrays.stream(extensions)
                    .filter(binding -> binding[0].equals(RemoteApiProviderService.PROVIDER_POINT))
                    .map(binding -> binding[1]).collect(java.util.stream.Collectors.toUnmodifiableSet());
            String distribution = event == OPEN_WINDOW_WITH_LAYOUT ? Bridge.string(input, 4096) : null;
            int count = input.readInt();
            if (count < 1 || count > 128) throw new IOException("Invalid library count");
            URL[] urls = new URL[count];
            for (int i = 0; i < count; i++) urls[i] = new File(Bridge.string(input)).toURI().toURL();
            Path first = Path.of(java.net.URI.create(urls[0].toExternalForm()));
            Path pluginPath = distribution == null ? first : Path.of(distribution);
            if (!pluginPath.isAbsolute() || !first.normalize().startsWith(pluginPath.normalize()))
                throw new IOException("Window archive is outside the plugin directory");
            var libraries = pool.windowLibraries(urls, distribution == null ? null : pluginPath.normalize(),
                                                services.length != 0 || servers.length != 0);
            try {
                loader = new WindowLoader(libraries.plugin(), libraries.catalog(), pluginPath, libraries.retired(),
                                          pool.retiredWindowArchives);
            } catch (RuntimeException | LinkageError failure) {
                pool.retiredWindowArchives.release(libraries.retired());
                throw failure;
            }
            host = new WindowHost(name, project, new DataOutputStream(bytes));
            host.typedToggleControls = Boolean.getBoolean("potpourri.window.typedToggles");
            host.typedToggleButtons = host.typedToggleControls
                    && Boolean.getBoolean("potpourri.window.typedToggleButtons");
            host.structuredServiceToolbars = host.typedToggleButtons
                    && Boolean.getBoolean("potpourri.window.structuredServiceToolbars");
            host.structuredTables = Boolean.getBoolean("potpourri.window.structuredTables");
            loader.backendRpcProviders = backendRpcProviders;
            loader.host = host;
            host.requestUpdate = () -> loader.uiChanged.set(true);
            host.fileEditors = project.editors;
            host.backgroundError = loader::takeError;
            host.beforeRender = () -> loader.uiChanged.set(false);
            host.reportBackgroundError = failure -> loader.report("Window action failed: ", describe(failure));
            host.services = services;
            host.servers = servers;
            Bridge.installBindings(loader, extensions);
            openProject = com.intellij.openapi.application.ApplicationManager.registerOpenProject(loader, project);
        }

        byte[] render(int index, String factory, String text) throws Exception {
            return onEdt(reply -> {
                if (index == -1) lifecycleMarker("edt-entered", key);
                host.frame(index, factory, text, reply);
            });
        }

        byte[] setProjected(boolean projected) throws Exception {
            onEdt(reply -> {
                host.setProjected(projected);
                reply.accept(null);
            });
            return new byte[] {1};
        }

        byte[] nativeMenu(int event, long token, int command) throws Exception {
            return onEdt(reply -> host.frame(event, null, null, reply, token, command));
        }

        byte[] tableAction(long token, int command) throws Exception {
            return onEdt(reply -> host.frame(TABLE_ACTION, null, null, reply, token, command));
        }

        byte[] enableSettingsChoices() throws Exception {
            return onEdt(reply -> {
                host.enableSettingsChoices();
                host.frame(-3, null, null, reply);
            });
        }

        byte[] finishSettingsChoice(long token, String value) throws Exception {
            if (!host.hasSettingsChoice(token)) throw new IOException("The settings file prompt has expired");
            SettingsDictionaryFiles.Selection selection = null;
            com.intellij.openapi.vfs.VirtualFile file = null;
            String failure = null;
            if (!value.isEmpty()) {
                try {
                    Path root = Path.of(project.basePath);
                    Path path = Path.of(value);
                    if (!root.isAbsolute() || !root.equals(root.toRealPath()) || !path.startsWith(root)
                            || path.equals(root) || !path.equals(path.normalize()) || !path.toString().equals(value))
                        throw new IOException("Selection is outside the window project");
                    selection = SettingsDictionaryFiles.prepare(path);
                    var thread = Thread.currentThread();
                    var previous = thread.getContextClassLoader();
                    try {
                        thread.setContextClassLoader(loader);
                        file = com.intellij.openapi.vfs.VirtualFileManager.getInstance().findFileByNioPath(path);
                    } finally {
                        thread.setContextClassLoader(previous);
                    }
                } catch (IOException | IllegalArgumentException rejected) {
                    selection = null;
                    failure = "The selected dictionary is unavailable or outside this project.";
                }
            }
            var verified = selection;
            var selected = file;
            var detail = failure;
            return onEdt(reply -> {
                host.finishSettingsChoice(token, verified, selected, detail);
                host.frame(-3, null, null, reply);
            });
        }

        byte[] attachEditor(Bridge.EditorInput snapshot) throws Exception {
            if (snapshot.file().source.getBytes(StandardCharsets.UTF_8).length > 64 * 1024)
                throw new IOException("The editor text exceeds the 64 KiB tool window limit");
            if (!snapshot.path().isEmpty()) {
                var path = Path.of(snapshot.path());
                if (project.basePath == null || !path.isAbsolute() || path.getFileName() == null
                        || !path.normalize().startsWith(Path.of(project.basePath))
                        || path.normalize().equals(Path.of(project.basePath)))
                    throw new IOException("The editor file must be inside the window project root");
            }
            return onEdt(reply -> {
                host.attachEditor(snapshot);
                host.frame(-3, null, null, reply);
            });
        }

        byte[] setChangedFiles(List<String> paths) throws Exception {
            if (!paths.isEmpty() && project.basePath == null) {
                throw new IOException("The window has no local project root");
            }
            var files = new LinkedHashSet<Path>();
            if (!paths.isEmpty()) {
                Path root = Path.of(project.basePath).toRealPath();
                for (String value : paths) {
                    Path relative;
                    try {
                        relative = Path.of(value);
                    } catch (InvalidPathException failure) {
                        throw new IOException("Invalid changed file path", failure);
                    }
                    if (value.isEmpty() || relative.isAbsolute() || relative.normalize().startsWith("..")) {
                        throw new IOException("The changed file must be inside the window project root");
                    }
                    Path file = root.resolve(relative).normalize();
                    if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && file.toRealPath().equals(file)) {
                        files.add(file);
                    }
                }
            }
            return onEdt(reply -> {
                project.changedFiles = List.copyOf(files);
                host.frame(-3, null, null, reply);
            });
        }

        private byte[] onEdt(Consumer<Consumer<Throwable>> render) throws Exception {
            var result = new CompletableFuture<byte[]>();
            SwingUtilities.invokeLater(() -> {
                if (result.isDone() || project.isDisposed()) {
                    result.completeExceptionally(new com.intellij.openapi.progress.ProcessCanceledException());
                    return;
                }
                bytes.reset();
                Thread thread = Thread.currentThread();
                ClassLoader previous = thread.getContextClassLoader();
                try {
                    thread.setContextClassLoader(loader);
                    render.accept(failure -> {
                        if (LIFECYCLE_DIAGNOSTICS && (host.isDisposed() || project.isDisposed()))
                            lifecycleMarker("late-callback", key);
                        if (failure == null) result.complete(bytes.toByteArray());
                        else result.completeExceptionally(failure);
                    });
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                } finally {
                    thread.setContextClassLoader(previous);
                }
            });
            try {
                return result.get();
            } catch (InterruptedException interrupted) {
                // Invalidate queued EDT work before the open failure retires the owner.
                result.cancel(false);
                throw interrupted;
            }
        }

        byte[] backendContracts(long key) throws IOException {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(loader);
                if (host.isDisposed()) throw new IOException("Backend window ended");
                var capability = loader.backendRpcProviders.isEmpty()
                        ? new RemoteApiProviderService.Capability(List.of(), false)
                        : com.intellij.openapi.application.ApplicationManager.getApplication()
                                .getService(RemoteApiProviderService.class).capability(project, loader.backendRpcProviders);
                var result = new ByteArrayOutputStream();
                try (var out = new DataOutputStream(result)) {
                    out.writeInt(BACKEND_CONTRACT_MAGIC);
                    out.writeShort(BACKEND_CONTRACT_PROTOCOL);
                    out.writeLong(key);
                    out.writeByte(capability.incomplete() ? 1 : 0);
                    out.writeByte(capability.contracts().size());
                    for (var contract : capability.contracts()) {
                        out.writeByte(contract.resolved() ? 1 : 0);
                        writeContractField(out, contract.provider());
                        writeContractField(out, contract.descriptor());
                        writeContractField(out, contract.api());
                        writeContractField(out, contract.abi());
                    }
                }
                return result.toByteArray();
            } finally {
                thread.setContextClassLoader(previous);
            }
        }

        private static void writeContractField(DataOutputStream out, String value) throws IOException {
            var encoded = value.getBytes(StandardCharsets.UTF_8);
            if (encoded.length == 0 || encoded.length > 512) throw new IOException("Invalid RPC contract field");
            out.writeShort(encoded.length);
            out.write(encoded);
        }

        private CompletableFuture<Void> disposeWindow() {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(loader);
                return com.intellij.openapi.application.ApplicationManager.disposeWindowResources(loader, () -> {
                    try { host.close(); }
                    finally {
                        try {
                            // Persist while project services still own their live state.
                            com.intellij.openapi.application.ApplicationManager.closeProjectWorkspace(loader, project);
                        } finally {
                            try { com.intellij.openapi.util.Disposer.dispose(project); }
                            finally {
                                try {
                                    com.intellij.openapi.application.ApplicationManager.disposeProjectBus(loader, project);
                                } finally {
                                    com.intellij.openapi.util.Disposer.disposeWindowResources(loader);
                                }
                            }
                        }
                    }
                });
            } catch (RuntimeException | LinkageError failure) {
                return CompletableFuture.failedFuture(failure);
            } finally {
                thread.setContextClassLoader(previous);
            }
        }

        private void releaseWindow() {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(loader);
                try { com.intellij.openapi.application.ApplicationManager.release(loader); }
                finally { com.intellij.openapi.util.Disposer.release(loader); }
            } finally {
                thread.setContextClassLoader(previous);
                project.releaseUserData();
                com.intellij.openapi.extensions.ExtensionPointName.release(loader);
                com.intellij.ide.plugins.PluginManagerCore.release(loader);
                try { loader.close(); }
                catch (IOException failure) { throw new CompletionException(failure); }
            }
        }

        public void close() throws IOException {
            project.disposed = true;
            openProject.close();
            boolean edt = SwingUtilities.isEventDispatchThread();
            CompletableFuture<Void> disposal;
            if (edt) {
                disposal = disposeWindow();
            } else {
                // Allow the suspended action to unwind before its loader is disposed.
                SwingUtilities.invokeLater(host::cancelModal);
                disposal = CompletableFuture.supplyAsync(this::disposeWindow, SwingUtilities::invokeLater)
                        .thenCompose(result -> result);
            }
            if (edt && disposal.isDone()) {
                try { disposal.join(); }
                finally { releaseWindow(); }
                return;
            }

            var released = disposal.whenCompleteAsync((result, failure) -> releaseWindow(), SwingUtilities::invokeLater);
            if (edt) {
                released.exceptionally(failure -> {
                    failure.printStackTrace(System.err);
                    return null;
                });
                return;
            }
            try { released.join(); }
            catch (CompletionException failure) { throw new IOException("Could not close window", failure.getCause()); }
        }
    }

    byte[] handle(DataInputStream input, long key, int event) throws Exception {
        if (event == -2) {
            Entry removed = windows.remove(key);
            if (removed != null) removed.close();
            return new byte[0];
        }
        if (event == -1 || event == -5 || event == OPEN_WINDOW_WITH_LAYOUT) {
            lifecycleMarker("open-header", key);
            String factory = Bridge.string(input);
            Entry entry = new Entry(this, input, key, event);
            lifecycleMarker("window-initialized", key);
            try {
                if (windows.containsKey(key)) throw new IOException("Window already open");
                byte[] frame = entry.render(-1, factory, null);
                lifecycleMarker("open-rendered", key);
                entry.openProject.initialized();
                windows.put(key, entry);
                return frame;
            } catch (Throwable failure) {
                try { entry.close(); }
                catch (Exception | LinkageError cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }
        if (event == -6) {
            int length = input.readInt();
            if (length < 0 || length > 128 * 1024) throw new EOFException("Invalid editor snapshot length");
            byte[] data = new byte[length];
            input.readFully(data);
            var entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown window");
            try (var snapshot = new DataInputStream(new ByteArrayInputStream(data))) {
                int version = snapshot.readInt();
                if (version != 0x4a5a0002) throw new IOException("Expected a read-only editor snapshot");
                var editor = Bridge.readEditor(snapshot, version);
                if (snapshot.read() != -1) throw new IOException("Unexpected editor snapshot data");
                return entry.attachEditor(editor);
            }
        }
        if (event == SERVICE_MENU_CHANGES_PENDING) {
            var entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown window");
            var services = entry.host.serviceView;
            boolean pending = entry.loader.hasError() || (services != null && services.modelUpdatePending());
            return new byte[] {(byte) (pending ? 1 : 0)};
        }
        if (event == -7) {
            int length = input.readInt();
            if (length < Integer.BYTES || length > CHANGE_FRAME_LIMIT) {
                throw new EOFException("Invalid changed-file snapshot length");
            }
            byte[] data = new byte[length];
            input.readFully(data);
            var entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown window");
            try (var snapshot = new DataInputStream(new ByteArrayInputStream(data))) {
                int count = snapshot.readInt();
                if (count < 0 || count > CHANGE_PATH_LIMIT) throw new IOException("Invalid changed-file count");
                var paths = new ArrayList<String>(count);
                for (int i = 0; i < count; i++) paths.add(Bridge.string(snapshot, 4096));
                if (snapshot.read() != -1) throw new IOException("Unexpected changed-file snapshot data");
                return entry.setChangedFiles(paths);
            }
        }
        if (event == PROBE_SERVICE_MENU) {
            if (!windows.containsKey(key)) throw new IOException("Unknown window");
            return new byte[] {1};
        }
        if (event == PARK_WINDOW_PROJECTION || event == RESTORE_WINDOW_PROJECTION) {
            var entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown window");
            return entry.setProjected(event == RESTORE_WINDOW_PROJECTION);
        }
        if (event == INVOKE_SERVICE_MENU || event == DISMISS_SERVICE_MENU) {
            long token = input.readLong();
            int command = event == INVOKE_SERVICE_MENU ? input.readInt() : -1;
            Entry entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown window");
            return entry.nativeMenu(event, token, command);
        }
        if (event == PROBE_BACKEND_CONTRACTS) {
            if (input.readUnsignedShort() != BACKEND_CONTRACT_PROTOCOL)
                throw new IOException("Unsupported backend contract protocol");
            Entry entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown backend window");
            return entry.backendContracts(key);
        }
        if (event == ENABLE_SETTINGS_CHOICE || event == FINISH_SETTINGS_CHOICE) {
            long token = event == FINISH_SETTINGS_CHOICE ? input.readLong() : 0;
            String path = event == FINISH_SETTINGS_CHOICE ? Bridge.string(input, 4096) : "";
            Entry entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown window");
            return event == ENABLE_SETTINGS_CHOICE ? entry.enableSettingsChoices() : entry.finishSettingsChoice(token, path);
        }
        if (event == TABLE_ACTION) {
            long token = input.readLong();
            int command = input.readInt();
            Entry entry = windows.get(key);
            if (entry == null) throw new IOException("Unknown window");
            if (!entry.host.structuredTables) throw new IOException("Table controls are unavailable");
            return entry.tableAction(token, command);
        }
        if (event < -4 || event >= 3072) throw new IOException("Invalid window event");
        String text = event >= 1536 && event < 2048 ? Bridge.string(input, 4096) : null;
        Entry entry = windows.get(key);
        if (entry == null) throw new IOException("Unknown window");
        if (event == -4) {
            boolean pending = entry.loader.hasError() || entry.loader.uiChanged.get() || entry.host.hasPendingUpdates.getAsBoolean();
            return new byte[] {(byte) (pending ? 1 : 0)};
        }
        return entry.render(event, null, text);
    }

    public static void main(String[] args) throws Exception {
        var out = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        lifecycleMarker("main", 0);
        var input = new DataInputStream(new BufferedInputStream(System.in));
        try (var pool = new WindowPool()) {
            while (true) {
                long key = input.readLong();
                int event = input.readInt();
                byte[] frame;
                try {
                    frame = pool.handle(input, key, event);
                } catch (Throwable failure) {
                    for (int i = 0; i < 16 && failure.getCause() != null; i++) failure = failure.getCause();
                    byte[] message = failure.toString().getBytes(StandardCharsets.UTF_8);
                    int length = Math.min(message.length, 4096);
                    var bytes = new ByteArrayOutputStream();
                    var error = new DataOutputStream(bytes);
                    error.writeByte(4);
                    error.writeInt(length);
                    error.write(message, 0, length);
                    frame = bytes.toByteArray();
                }
                out.writeInt(frame.length);
                out.write(frame);
                out.flush();
            }
        } catch (EOFException closed) {
            System.exit(0);
        }
    }
}
