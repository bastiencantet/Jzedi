package com.intellij.openapi.options;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogPanel;
import com.intellij.openapi.components.ProjectPreferenceStore;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataProvider;
import com.intellij.ide.DataManager;
import com.intellij.ide.actions.ShowSettingsUtilImpl;
import com.intellij.openapi.options.ex.Settings;
import com.intellij.openapi.options.newEditor.ConfigurableNavigator;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import java.awt.Component;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import potpourri.Bridge;

public abstract class ShowSettingsUtil implements ShowSettingsUtilEx {
    private static final ThreadLocal<Host> modal = new ThreadLocal<>();
    private static final ThreadLocal<Consumer<Session>> window = new ThreadLocal<>();

    public static ShowSettingsUtil getInstance() { return ApplicationManager.getApplication().getService(ShowSettingsUtilImpl.class); }
    public static String getSettingsMenuName() { return "Settings"; }

    @FunctionalInterface
    public interface Host {
        boolean edit(Project project, Configurable configurable, JComponent form);
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Settings require the Swing event dispatch thread");
    }

    private static <T> AutoCloseable bind(ThreadLocal<T> slot, T value) {
        requireEdt();
        T previous = slot.get();
        if (value == null) slot.remove();
        else slot.set(value);
        return () -> {
            requireEdt();
            if (previous == null) slot.remove();
            else slot.set(previous);
        };
    }

    public static AutoCloseable withHost(Host host) { return bind(modal, Objects.requireNonNull(host)); }
    public static AutoCloseable withWindowHost(Consumer<Session> host) { return bind(window, Objects.requireNonNull(host)); }
    public static AutoCloseable suspendWindowHost() { return bind(window, null); }

    private static final class OpenSettings {
        final List<Session> sessions = new ArrayList<>();
    }

    private static OpenSettings registry() { return ApplicationManager.getApplication().getService(OpenSettings.class); }

    public static final class Session {
        private final Project project;
        private final Configurable configurable;
        private final JComponent form;
        private final String title;
        private final OpenSettings owner;
        private final DataProvider previousProvider;
        private Runnable onClose;
        private boolean closed;
        private boolean accepted;

        private Session(Project project, Configurable configurable, JComponent form) {
            this.project = project;
            this.configurable = configurable;
            this.form = form;
            title = Objects.requireNonNullElse(configurable.getDisplayName(), getSettingsMenuName());
            previousProvider = DataManager.getDataProvider(form);
            if (!(configurable instanceof ConfigurableNavigator)) {
                var settings = new SinglePageSettings(this);
                DataManager.registerDataProvider(form, name -> {
                    if (Settings.KEY.is(name)) return closed ? null : settings;
                    if (CommonDataKeys.PROJECT.is(name) && project != null) return project;
                    return previousProvider == null ? null : previousProvider.getData(name);
                });
            }
            owner = registry();
            owner.sessions.add(this);
        }

        public JComponent form() { return form; }
        public String title() { return title; }
        public boolean isClosed() { return closed; }
        public boolean isAccepted() { return accepted; }
        public boolean owns(Project owner) { return project == owner; }
        public void onClose(Runnable callback) { onClose = Objects.requireNonNull(callback); }

        public void reset() {
            requireEdt();
            if (closed || (project != null && project.isDisposed()))
                throw new IllegalStateException("Settings are closed");
            configurable.reset();
        }

        public void apply() throws ConfigurationException {
            applyChanges();
            accepted = true;
            closed = true;
            release();
        }

        public void applyChanges() throws ConfigurationException {
            requireEdt();
            if (closed) throw new IllegalStateException("Settings are closed");
            if (project != null && project.isDisposed()) {
                cancel();
                throw new IllegalStateException("Project is closed");
            }
            if (configurable.isModified()) {
                if (!(configurable instanceof ConfigurableNavigator)) validateForm(form);
                configurable.apply();
            }
            var servers = ApplicationManager.getApplication().getServiceIfCreated(RemoteServersManager.class);
            if (servers != null) servers.saveSettings();
            ((ApplicationManager) ApplicationManager.getApplication()).saveComponentSettings();
            ProjectPreferenceStore.save(project);
        }

        public void cancel() {
            requireEdt();
            if (closed) return;
            closed = true;
            try { configurable.cancel(); }
            finally { release(); }
        }

        private void release() {
            owner.sessions.remove(this);
            try { configurable.disposeUIResources(); }
            finally {
                if (!(configurable instanceof ConfigurableNavigator)) {
                    if (previousProvider == null) DataManager.removeDataProvider(form);
                    else DataManager.registerDataProvider(form, previousProvider);
                }
                if (onClose != null) onClose.run();
            }
        }
    }

    private static final class SinglePageSettings extends Settings {
        private final Session session;
        private SinglePageSettings(Session session) {
            super(List.of(group(session.title(), List.of(session.configurable))));
            this.session = session;
        }
        @Override protected Promise<Object> selectImpl(Configurable page) {
            return !session.isClosed() && page == session.configurable
                    ? Promises.resolvedPromise(null) : Promises.rejectedPromise();
        }
        @Override protected Configurable getConfigurableWithInitializedUiComponentImpl(Configurable page, boolean initialize) {
            return !session.isClosed() && page == session.configurable ? page : null;
        }
        @Override protected void checkModifiedImpl(Configurable page) { if (!session.isClosed()) session.form.repaint(); }
        @Override protected void setSearchText(String text) {
            session.form.getAccessibleContext().setAccessibleDescription(text);
        }
        @Override public void reload() { if (!session.isClosed()) session.reset(); }
    }

    public static void validateForm(JComponent form) throws ConfigurationException {
        var validation = com.intellij.openapi.ui.ComponentValidator.firstBlocking(form);
        if (validation != null) throw new ConfigurationException(validation.message);
        if (form instanceof DialogPanel panel) {
            try { panel.validateInput(); }
            catch (DialogPanel.InvalidInput failure) {
                throw new ConfigurationException(failure.getMessage(), failure, ConfigurationException.getDefaultTitle());
            }
        }
    }

    public static Session prepareSession(Project project, Configurable configurable) {
        requireEdt();
        Objects.requireNonNull(configurable);
        var current = potpourri.WindowPool.currentWindowProject();
        if (project != null && (project.isDisposed() || current != null && current != project))
            throw new IllegalStateException("The settings project is closed or belongs to another worker");
        try {
            var form = Objects.requireNonNull(configurable.createComponent(), "Settings have no form");
            if (!(configurable instanceof ConfigurableNavigator)) configurable.reset();
            return new Session(project, configurable, form);
        } catch (RuntimeException | Error failure) {
            try { configurable.disposeUIResources(); }
            catch (RuntimeException | Error cleanup) { if (cleanup != failure) failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private boolean open(Project project, Configurable configurable, Runnable initialize) {
        var session = prepareSession(project, configurable);
        boolean transferred = false;
        try {
            if (initialize != null) initialize.run();
            if (session.closed) return session.accepted;
            Consumer<Session> deferred = window.get();
            if (deferred != null) {
                deferred.accept(session);
                transferred = true;
                // A window may stay open past the plugin call. Never claim an unconfirmed edit.
                return session.accepted;
            }
            Host host = modal.get();
            boolean confirm = host == null ? Bridge.confirm(session.title(), session.form())
                                           : host.edit(project, configurable, session.form());
            if (confirm && !session.closed) session.apply();
            return session.accepted;
        } catch (ConfigurationException error) {
            throw new IllegalStateException(error.getMessage(), error);
        } finally {
            if (!transferred) session.cancel();
        }
    }

    public void showSettingsDialog(Project project, Configurable configurable) {
        open(project, configurable, null);
    }

    public <T extends Configurable> void showSettingsDialog(Project project, Class<T> type) {
        showSettingsDialog(project, type, null);
    }

    public <T extends Configurable> void showSettingsDialog(Project project, Class<T> type,
                                                            Consumer<? super T> initialize) {
        requireEdt();
        T configurable = create(project, type);
        editConfigurable(project, configurable, initialize);
    }

    public static <T extends Configurable> T create(Project project, Class<T> type) {
        Class<? extends T> implementation = type;
        if (type.isInterface() || Modifier.isAbstract(type.getModifiers()))
            implementation = findConfigurable(type, project);

        try {
            if (project != null) {
                try { return implementation.getConstructor(Project.class).newInstance(project); }
                catch (NoSuchMethodException absent) { /* Try an application-level form. */ }
            }
            return implementation.getConstructor().newInstance();
        } catch (InvocationTargetException failure) {
            throw new IllegalStateException("Cannot initialize " + type.getName(), failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot construct " + type.getName(), failure);
        }
    }

    private static <T extends Configurable> Class<? extends T> findConfigurable(Class<T> type, Project project) {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        var candidates = new ArrayList<>(application.declaredImplementations("@applicationConfigurable:"));
        if (project != null) candidates.addAll(application.declaredImplementations("@projectConfigurable:"));
        Class<? extends T> match = null;
        for (String candidate : candidates) {
            Class<?> declared = loadConfigurable(candidate);
            if (!type.isAssignableFrom(declared)) continue;
            var implementation = declared.asSubclass(type);
            if (match != null && match != implementation)
                throw new IllegalStateException("Multiple settings pages implement " + type.getName());
            match = implementation;
        }
        if (match == null) throw new UnsupportedOperationException("No registered settings page for " + type.getName());
        return match;
    }

    protected static Class<?> loadConfigurable(String name) {
        try {
            return Class.forName(name, false, Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException failure) {
            throw new IllegalStateException("Cannot load settings page " + name, failure);
        }
    }

    public void showSettingsDialog(Project project, String name) {
        open(project, findByName(project, name), null);
    }

    public boolean editConfigurable(Project project, Configurable configurable) {
        return open(project, configurable, null);
    }

    public boolean editConfigurable(Project project, Configurable configurable, Runnable initialize) {
        return open(project, configurable, initialize);
    }

    public <T extends Configurable> boolean editConfigurable(Project project, T configurable,
                                                            Consumer<? super T> initialize) {
        return open(project, configurable, initialize == null ? null : () -> initialize.accept(configurable));
    }

    public boolean editConfigurable(Component parent, Configurable configurable) {
        return open(projectFor(parent), configurable, null);
    }

    public boolean editConfigurable(Component parent, String name) { return editConfigurable(parent, name, (Runnable) null); }
    public boolean editConfigurable(Component parent, String name, Runnable initialize) {
        var project = projectFor(parent);
        return open(project, findByName(project, name), initialize);
    }

    public boolean editConfigurable(Component parent, Configurable configurable, Runnable initialize) {
        return open(projectFor(parent), configurable, initialize);
    }

    public boolean editConfigurable(Project project, String dimensionKey, Configurable configurable) {
        return open(project, configurable, null);
    }

    public boolean editConfigurable(Project project, String dimensionKey, Configurable configurable,
                                    boolean showApplyButton) {
        return open(project, configurable, null);
    }

    public boolean editConfigurable(Component parent, String dimensionKey, Configurable configurable) {
        return open(projectFor(parent), configurable, null);
    }

    public static ConfigurableGroup group(String name, List<? extends Configurable> pages) {
        var entries = List.copyOf(pages);
        return new ConfigurableGroup() {
            @Override public String getDisplayName() { return name; }
            @Override public Configurable[] getConfigurables() { return entries.toArray(Configurable[]::new); }
        };
    }

    public static List<Configurable> declaredPages(Project project, boolean applicationPages, boolean projectPages) {
        var application = (ApplicationManager)ApplicationManager.getApplication();
        var result = new ArrayList<Configurable>();
        if (applicationPages) {
            for (var implementation : new LinkedHashSet<>(application.declaredImplementations("@applicationConfigurable:")))
                result.add(create(null, loadConfigurable(implementation).asSubclass(Configurable.class)));
        }
        if (projectPages && project != null) {
            for (var implementation : new LinkedHashSet<>(application.declaredImplementations("@projectConfigurable:")))
                result.add(create(project, loadConfigurable(implementation).asSubclass(Configurable.class)));
        }
        return List.copyOf(result);
    }

    private static Project projectFor(Component parent) {
        return parent == null ? potpourri.WindowPool.currentWindowProject()
                : CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(parent));
    }

    protected static Configurable findByName(Project project, String name) {
        var application = (ApplicationManager)ApplicationManager.getApplication();
        String implementation = project == null ? null : application.declaredValue("@projectConfigurable:" + name);
        if (implementation != null) return create(project, loadConfigurable(implementation).asSubclass(Configurable.class));
        implementation = application.declaredValue("@applicationConfigurable:" + name);
        if (implementation != null) return create(null, loadConfigurable(implementation).asSubclass(Configurable.class));
        for (var page : declaredPages(project, true, true)) {
            if (Objects.equals(page.getDisplayName(), name) || page instanceof ConfigurableWithId identified
                    && Objects.equals(identified.getId(), name)) return page;
        }
        throw new UnsupportedOperationException("No registered settings page for " + name);
    }

    public void showSettingsDialog(Project project, ConfigurableGroup... groups) {
        openGroups(project, List.of(groups), null, null);
    }

    @Override public Object showSettingsDialog(Project project, List<? extends ConfigurableGroup> groups,
            Continuation<? super Unit> continuation) {
        openGroups(project, groups, null, null);
        return Unit.INSTANCE;
    }

    public void showSettingsDialog(Project project, Predicate<? super Configurable> filter,
            Consumer<? super Configurable> initialize) {
        requireEdt();
        var pages = declaredPages(project, true, true);
        var match = pages.stream().filter(filter).findFirst().orElseThrow(() ->
                new UnsupportedOperationException("No registered settings page matches the predicate"));
        openGroups(project, List.of(group(getSettingsMenuName(), pages)), match,
                initialize == null ? null : () -> initialize.accept(match));
    }

    protected void openGroups(Project project, List<? extends ConfigurableGroup> groups, Configurable selected,
            Runnable initialize) {
        open(project, new ConfigurableNavigator(project, groups, selected), initialize);
    }

    public void closeSettings(Project project, Component component) {
        requireEdt();
        var sessions = registry().sessions;
        for (int i = sessions.size() - 1; i >= 0; i--) {
            var candidate = sessions.get(i);
            if (!candidate.owns(project)) continue;
            if (component == null || SwingUtilities.isDescendingFrom(component, candidate.form())
                    || SwingUtilities.isDescendingFrom(candidate.form(), component)) {
                candidate.cancel();
                return;
            }
        }
    }
}
