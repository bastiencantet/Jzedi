package com.intellij.openapi.options;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogPanel;
import com.intellij.openapi.components.ProjectPreferenceStore;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import java.awt.Component;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import potpourri.Bridge;

public abstract class ShowSettingsUtil {
    private static final ShowSettingsUtil INSTANCE = new ShowSettingsUtil() {};
    private static final ThreadLocal<Host> modal = new ThreadLocal<>();
    private static final ThreadLocal<Consumer<Session>> window = new ThreadLocal<>();

    public static ShowSettingsUtil getInstance() { return INSTANCE; }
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

    public static final class Session {
        private final Project project;
        private final Configurable configurable;
        private final JComponent form;
        private final String title;
        private boolean closed;
        private boolean accepted;

        private Session(Project project, Configurable configurable, JComponent form) {
            this.project = project;
            this.configurable = configurable;
            this.form = form;
            title = Objects.requireNonNullElse(configurable.getDisplayName(), getSettingsMenuName());
        }

        public JComponent form() { return form; }
        public String title() { return title; }
        public boolean isClosed() { return closed; }
        public boolean owns(Project owner) { return project == owner; }

        public void reset() {
            requireEdt();
            if (closed || (project != null && project.isDisposed()))
                throw new IllegalStateException("Settings are closed");
            configurable.reset();
        }

        public void apply() throws ConfigurationException {
            requireEdt();
            if (closed) throw new IllegalStateException("Settings are closed");
            if (project != null && project.isDisposed()) {
                cancel();
                throw new IllegalStateException("Project is closed");
            }
            if (configurable.isModified()) {
                var validation = com.intellij.openapi.ui.ComponentValidator.firstBlocking(form);
                if (validation != null) throw new ConfigurationException(validation.message);
                if (form instanceof DialogPanel panel) {
                    try {
                        panel.validateInput();
                    } catch (DialogPanel.InvalidInput failure) {
                        throw new ConfigurationException(failure.getMessage(), failure, ConfigurationException.getDefaultTitle());
                    }
                }
                configurable.apply();
            }
            var servers = ApplicationManager.getApplication().getServiceIfCreated(RemoteServersManager.class);
            if (servers != null) servers.saveSettings();
            ((ApplicationManager) ApplicationManager.getApplication()).saveComponentSettings();
            ProjectPreferenceStore.save(project);
            accepted = true;
            closed = true;
            configurable.disposeUIResources();
        }

        public void cancel() {
            requireEdt();
            if (closed) return;
            closed = true;
            try { configurable.cancel(); }
            finally { configurable.disposeUIResources(); }
        }
    }

    private boolean open(Project project, Configurable configurable, Runnable initialize) {
        requireEdt();
        if (project != null && project.isDisposed()) throw new IllegalStateException("Project is closed");
        Objects.requireNonNull(configurable);
        Session session = null;
        boolean transferred = false;
        try {
            JComponent form = Objects.requireNonNull(configurable.createComponent(), "Settings have no form");
            configurable.reset();
            if (initialize != null) initialize.run();
            session = new Session(project, configurable, form);
            Consumer<Session> deferred = window.get();
            if (deferred != null) {
                deferred.accept(session);
                transferred = true;
                // A window may stay open past the plugin call. Never claim an unconfirmed edit.
                return session.accepted;
            }
            Host host = modal.get();
            boolean confirm = host == null ? Bridge.confirm(session.title(), form)
                                           : host.edit(project, configurable, form);
            if (confirm) session.apply();
            return session.accepted;
        } catch (ConfigurationException error) {
            throw new IllegalStateException(error.getMessage(), error);
        } finally {
            if (session == null) configurable.disposeUIResources();
            else if (!transferred) session.cancel();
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

    private static <T extends Configurable> T create(Project project, Class<T> type) {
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

    private static Class<?> loadConfigurable(String name) {
        try {
            return Class.forName(name, false, Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException failure) {
            throw new IllegalStateException("Cannot load settings page " + name, failure);
        }
    }

    public void showSettingsDialog(Project project, String name) {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        String implementation = project == null ? null : application.declaredValue("@projectConfigurable:" + name);
        if (implementation == null) implementation = application.declaredValue("@applicationConfigurable:" + name);
        if (implementation == null) throw new UnsupportedOperationException("No registered settings page for " + name);
        showSettingsDialog(project, loadConfigurable(implementation).asSubclass(Configurable.class));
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
        return open(null, configurable, null);
    }

    public boolean editConfigurable(Component parent, Configurable configurable, Runnable initialize) {
        return open(null, configurable, initialize);
    }

    public boolean editConfigurable(Project project, String dimensionKey, Configurable configurable) {
        return open(project, configurable, null);
    }

    public boolean editConfigurable(Project project, String dimensionKey, Configurable configurable,
                                    boolean showApplyButton) {
        return open(project, configurable, null);
    }

    public boolean editConfigurable(Component parent, String dimensionKey, Configurable configurable) {
        return open(null, configurable, null);
    }
}
