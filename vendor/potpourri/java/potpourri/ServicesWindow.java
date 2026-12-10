package potpourri;

import com.intellij.execution.services.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.wm.*;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import com.intellij.remoteServer.configuration.RemoteServer;
import com.intellij.ui.content.ContentFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;

/** Renders declarative service providers; never connects a remote server automatically. */
public final class ServicesWindow implements ToolWindowFactory {
    private final List<ServerType<?>> servers = new ArrayList<>();
    private final java.util.Map<ServerType<?>, RemoteServer<?>> manual = new java.util.IdentityHashMap<>();
    private final JPanel tree = new JPanel();
    private final JPanel details = new JPanel();
    private final List<ServiceViewContributor<?>> providers = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private Project project;
    private ServiceViewDescriptor selection;
    private ToolWindow window;
    private JComponent toolbar;
    private final AtomicBoolean changed = new AtomicBoolean();
    private Branch restoreSelection;
    private record Target(Object value) {}

    private final class SelectionPanel extends JPanel implements UiDataProvider, DataProvider {
        private final Object value;
        private final DataProvider extra;

        SelectionPanel(Target target, ServiceViewDescriptor descriptor) {
            value = target.value() instanceof ServiceViewProvidingContributor<?, ?> nested
                ? nested.asService() : target.value();
            extra = descriptor.getDataProvider();
        }

        public Object getData(String id) { return extra == null ? null : extra.getData(id); }

        public void uiDataSnapshot(DataSink sink) {
            sink.set(CommonDataKeys.PROJECT, project);
            sink.set(PlatformCoreDataKeys.CONTEXT_COMPONENT, this);
            sink.set(PlatformDataKeys.TOOL_WINDOW, window);
            sink.set(PlatformDataKeys.TOOL_WINDOW_ID, window.getId());
            sink.set(ServiceViewActionUtils.CONTRIBUTORS_KEY, java.util.Set.copyOf(providers));
            if (value != null) {
                sink.set(PlatformCoreDataKeys.SELECTED_ITEM, value);
                sink.set(PlatformCoreDataKeys.SELECTED_ITEMS, new Object[]{value});
            }
        }
    }

    private void clearDetails() {
        if (toolbar != null) toolbar.setEnabled(false);
        toolbar = null;
        details.removeAll();
    }
    private int remaining;
    private JButton active;
    private record Branch(Branch parent, String provider, String id, int occurrence) {}
    private final java.util.Set<Branch> expanded = new java.util.HashSet<>();
    private java.util.Set<Branch> restoring = java.util.Set.of();

    // Roles travel separately from localized labels and plugin-provided text.
    enum Role { REFRESH, NOTICE, TYPE, ADD, REMOVE, BRANCH, ITEM, EMPTY, ERROR, DETAILS }
    record Row(Role role, int depth) {}
    private static <T extends JComponent> T mark(T component, Role role, int depth) {
        component.putClientProperty(Row.class, new Row(role, depth));
        return component;
    }
    private static JLabel error(String message, int depth) {
        return mark(new JLabel(message), Role.ERROR, depth);
    }

    private static Object instantiate(String name, Class<?> api, Project project) throws Exception {
        Class<?> type = Class.forName(name, false, Thread.currentThread().getContextClassLoader()).asSubclass(api);
        try {
            return type.getConstructor().newInstance();
        } catch (NoSuchMethodException absent) {
            return type.getConstructor(Project.class).newInstance(project);
        }
    }

    private static String diagnostic(String name, Throwable error) {
        for (int i = 0; i < 12 && error.getCause() != null; i++) error = error.getCause();
        String message = name + " — " + error;
        return message.substring(0, Math.min(message.length(), 512));
    }

    @Override public void createToolWindowContent(Project project, ToolWindow window) {
        this.project = project;
        this.window = window;
        WindowHost host = (WindowHost) window;
        var owner = window.getContentManager();
        Disposer.register(owner, this::deselect);
        project.getMessageBus().connect(owner).subscribe(ServiceEventListener.TOPIC, event -> changed.set(true));
        host.hasPendingUpdates = changed::get;
        host.beforeSnapshot = () -> {
            if (changed.getAndSet(false)) refresh(true);
        };
        for (String name : host.servers) {
            try {
                var server = (ServerType<?>) instantiate(name, ServerType.class, project);
                servers.add(server);
                ServerType.EP_NAME.register(server);
            } catch (Exception | LinkageError error) { failures.add(diagnostic(name, error)); }
        }
        for (String name : host.services) {
            try {
                providers.add((ServiceViewContributor<?>) instantiate(name, ServiceViewContributor.class, project));
            } catch (Exception | LinkageError error) { failures.add(diagnostic(name, error)); }
        }
        var root = new JPanel();
        var refresh = new JButton("Refresh");
        refresh.addActionListener(event -> refresh(false));
        root.add(mark(refresh, Role.REFRESH, 0));
        root.add(tree);
        root.add(mark(new JSeparator(), Role.DETAILS, 0));
        root.add(details);
        refresh(false);
        owner.addContent(ContentFactory.getInstance().createContent(root, "Services", false));
    }

    private void refresh(boolean preserveSelection) {
        if (!preserveSelection) changed.set(false);
        restoreSelection = preserveSelection && active != null ? (Branch) active.getClientProperty(Branch.class) : null;
        restoring = java.util.Set.copyOf(expanded);
        expanded.clear();
        try {
            rebuildTree();
        } finally {
            restoring = java.util.Set.of();
            restoreSelection = null;
        }
    }

    private void deselect() {
        clearDetails();
        var previous = selection;
        selection = null;
        if (previous != null) {
            try { previous.onNodeUnselected(); }
            catch (Exception | LinkageError error) { details.add(error(diagnostic("Selection", error), 0)); }
        }
    }

    private void rebuildTree() {
        active = null;
        tree.removeAll();
        if (restoreSelection == null) deselect();
        remaining = 210;
        if (!servers.isEmpty()) tree.add(mark(new JLabel("Configurations last for this session. The plugin may contact the server."), Role.NOTICE, 0));
        for (ServerType<?> server : servers) {
            try { tree.add(mark(new JLabel(server.getPresentableName()), Role.TYPE, 0)); }
            catch (Exception | LinkageError error) { tree.add(error(diagnostic(server.getId(), error), 0)); }
        }
        for (String failure : failures) tree.add(error(failure, 0));
        var siblings = new java.util.HashMap<Branch, Integer>();
        for (var provider : providers) {
            try {
                var descriptor = provider.getViewDescriptor(project);
                var title = descriptor.getPresentation().getPresentableText();
                addBranch(tree, title, provider, descriptor, 0, null, siblings);
            } catch (Exception | LinkageError error) {
                tree.add(error(diagnostic(provider.getClass().getName(), error), 0));
            }
        }
        for (var type : servers) {
            try {
                var current = manual.get(type);
                String label = current == null ? "Add default configuration · " + type.getPresentableName()
                    : "Remove session configuration · " + current.getName();
                var button = new JButton(label);
                button.addActionListener(event -> {
                    String failure = null;
                    try {
                        var manager = RemoteServersManager.getInstance();
                        if (current == null) {
                            var server = manager.createServer(type);
                            manual.put(type, server);
                            manager.addServer(server);
                        } else {
                            manual.remove(type);
                            manager.removeServer(current);
                        }
                    } catch (Exception | LinkageError error) { failure = diagnostic(label, error); }
                    refresh(false);
                    if (failure != null) details.add(error(failure, 0));
                });
                tree.add(mark(button, current == null ? Role.ADD : Role.REMOVE, 0));
            } catch (Exception | LinkageError error) { tree.add(error(diagnostic(type.getId(), error), 0)); }
        }
        if (restoreSelection != null && active == null) deselect();
    }

    private Branch branchKey(String label, ServiceViewContributor<?> provider, ServiceViewDescriptor descriptor,
                             Branch parent, java.util.Map<Branch, Integer> siblings) {
        String id;
        try { id = descriptor.getId(); }
        catch (RuntimeException | LinkageError unavailable) { id = label; }
        String type = provider.getClass().getName();
        var key = new Branch(parent, type, id == null ? label : id, 0);
        return new Branch(parent, type, key.id(), siblings.merge(key, 1, Integer::sum));
    }

    private void identify(JButton button, Branch branch) {
        button.putClientProperty(Branch.class, branch);
        if (branch.equals(restoreSelection)) {
            active = button;
            button.setSelected(true);
        }
    }

    private void addBranch(JPanel panel, String label, ServiceViewContributor<?> provider, ServiceViewDescriptor descriptor, int depth,
                           Branch parent, java.util.Map<Branch, Integer> siblings) {
        var branch = branchKey(label, provider, descriptor, parent, siblings);
        var toggle = mark(new JButton(label), Role.BRANCH, depth);
        identify(toggle, branch);
        var children = new JPanel();
        children.setVisible(false);
        toggle.addActionListener(event -> {
            boolean expand = !children.isVisible();
            if (expand) {
                expanded.add(branch);
                if (children.getComponentCount() == 0) populate(children, provider, depth + 1, branch);
            } else {
                expanded.remove(branch);
                clearHiddenSelection(branch);
            }
            toggle.putClientProperty("expanded", expand);
            children.setVisible(expand);
        });
        toggle.putClientProperty(Target.class, new Target(provider));
        bind(toggle, descriptor);
        panel.add(toggle);
        panel.add(children);
        // Restore expansion without replaying selection, activation or server actions.
        if (restoring.contains(branch)) {
            expanded.add(branch);
            toggle.putClientProperty("expanded", true);
            children.setVisible(true);
            populate(children, provider, depth + 1, branch);
        }
    }

    private void clearHiddenSelection(Branch collapsed) {
        if (active == null) return;
        var selectedBranch = (Branch) active.getClientProperty(Branch.class);
        if (selectedBranch == null) return;
        for (var parent = selectedBranch.parent(); parent != null; parent = parent.parent()) {
            if (parent.equals(collapsed)) {
                active.setSelected(false);
                active = null;
                deselect();
                return;
            }
        }
    }

    private <T> void populate(JPanel panel, ServiceViewContributor<T> provider, int depth, Branch parent) {
        try {
            if (depth > 12) { panel.add(error("Maximum service depth reached", depth)); return; }
            var entries = provider.getServices(project);
            if (entries.isEmpty()) panel.add(mark(new JLabel("No services"), Role.EMPTY, depth));
            var siblings = new java.util.HashMap<Branch, Integer>();
            for (T entry : entries) {
                if (--remaining < 0) { panel.add(error("Service list truncated", depth)); break; }
                var descriptor = provider.getServiceDescriptor(project, entry);
                String label = descriptor.getPresentation().getPresentableText();
                if (entry instanceof ServiceViewContributor<?> nested) addBranch(panel, label, nested, descriptor, depth, parent, siblings);
                else {
                    var button = new JButton(label);
                    identify(button, branchKey(label, provider, descriptor, parent, siblings));
                    button.addActionListener(event -> select(button, descriptor));
                    button.putClientProperty(Target.class, new Target(entry));
                    bind(button, descriptor);
                    panel.add(mark(button, Role.ITEM, depth));
                }
            }
        } catch (Exception | LinkageError error) {
            panel.add(error(diagnostic(provider.getClass().getName(), error), depth));
        }
    }

    private void bind(JButton button, ServiceViewDescriptor descriptor) {
        button.putClientProperty("select", (Runnable) () -> select(button, descriptor));
        button.putClientProperty("activate", (Runnable) () -> {
            try {
                var event = new java.awt.event.MouseEvent(button, java.awt.event.MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(), 0, 0, 0, 2, false, java.awt.event.MouseEvent.BUTTON1);
                if (!descriptor.handleDoubleClick(event)) button.doClick(0);
            } catch (Exception | LinkageError failure) {
                clearDetails();
                details.add(error(diagnostic("Service action", failure), 0));
            }
        });
    }

    private void select(JButton button, ServiceViewDescriptor descriptor) {
        if (active != null) active.setSelected(false);
        active = button;
        active.setSelected(true);
        clearDetails();
        try {
            var previous = selection;
            selection = null;
            if (previous != null) previous.onNodeUnselected();
            if (descriptor == null) return;
            selection = descriptor;
            selection.onNodeSelected();
            SelectionPanel panel;
            try {
                panel = new SelectionPanel((Target)button.getClientProperty(Target.class), descriptor);
                var actions = descriptor.getToolbarActions();
                if (actions != null) {
                    var bar = new SwingActionToolbar("ServiceViewToolbar", actions, true) {
                        @Override public void updateActionsImmediately() {
                            try { super.updateActionsImmediately(); }
                            catch (Exception | LinkageError failure) {
                                removeAll();
                                add(error(diagnostic("Service toolbar", failure), 0));
                            }
                        }
                    };
                    bar.setTargetComponent(panel);
                    toolbar = bar;
                    panel.add(bar);
                }
                details.add(panel);
            } catch (Exception | LinkageError failure) {
                details.add(error(diagnostic("Service toolbar", failure), 0));
                panel = null;
            }
            JComponent view = selection.getContentComponent();
            if (view != null) (panel == null ? details : panel).add(view);
        } catch (Exception | LinkageError error) {
            details.add(error(diagnostic("Service details", error), 0));
        }
    }
}
