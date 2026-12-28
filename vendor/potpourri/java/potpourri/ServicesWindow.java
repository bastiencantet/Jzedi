package potpourri;

import com.intellij.execution.services.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.wm.*;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import com.intellij.remoteServer.configuration.RemoteServer;
import com.intellij.remoteServer.configuration.RemoteServerListener;
import com.intellij.ui.content.ContentFactory;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.*;
import org.jetbrains.concurrency.AsyncPromise;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;

/** Renders declarative service providers; never connects a remote server automatically. */
public final class ServicesWindow implements ToolWindowFactory {
    // The transport can reopen a window under a previously used key.
    private static final AtomicLong MENU_SEQUENCE = new AtomicLong();
    private final List<ServerType<?>> servers = new ArrayList<>();
    private final java.util.Map<ServerType<?>, RemoteServer<?>> manual = new java.util.IdentityHashMap<>();
    private final JPanel tree = new JPanel();
    private final JPanel details = new JPanel();
    private final List<ServiceViewContributor<?>> providers = new ArrayList<>();
    private final java.util.Map<Branch, ServiceViewDescriptor> contributorContexts = new java.util.HashMap<>();
    private final List<String> failures = new ArrayList<>();
    private Project project;
    private ServiceViewDescriptor selection;
    private SelectionLifetime selectionLifetime;
    private volatile boolean detached;
    private boolean selectionProjected;
    private long selectionRevision;
    private Object selectedService;
    private ToolWindow window;
    private SwingActionToolbar toolbar;
    private final AtomicBoolean changed = new AtomicBoolean();
    private record Target(Object value) {}

    private static Object serviceOf(Target target) {
        return target.value() instanceof ServiceViewProvidingContributor<?, ?> nested
            ? nested.asService() : target.value();
    }

    public static ServiceViewManager manager(Project project) {
        var windows = ToolWindowManager.getInstance(project);
        return new ServiceViewManager() {
            private ServicesWindow find(Class<?> contributor) {
                if (project.isDisposed()) return null;
                for (String id : windows.getToolWindowIds()) {
                    if (!(windows.getToolWindow(id) instanceof WindowHost host)) continue;
                    var view = host.serviceView;
                    if (view != null && view.isAttachedTo(project)
                            && view.providers.stream().anyMatch(contributor::isInstance)) return view;
                }
                return null;
            }

            @Override public String getToolWindowId(Class<?> contributor) {
                var view = find(contributor);
                return view == null ? null : view.window.getId();
            }

            private Promise<Void> perform(Object value, Class<?> contributor, boolean expand,
                                          boolean activate, boolean focus) {
                var view = find(contributor);
                if (view == null)
                    return Promises.rejectedPromise(new IllegalStateException("Service contributor is unavailable"));
                var result = new AsyncPromise<Void>();
                Runnable operation = () -> {
                    if (result.isCancelled()) return;
                    try {
                        if (find(contributor) != view || view.searching || view.rebuilding)
                            throw new IllegalStateException("Service view is unavailable");
                        view.applyChanges();
                        if (result.isCancelled()) return;
                        long revision = view.selectionRevision;
                        var button = view.findService(contributor, value);
                        if (!view.isAttachedTo(project) || !view.selectionIsCurrent(revision) || view.changed.get())
                            throw new IllegalStateException("Service view changed during navigation");
                        if (button == null || !button.isEnabled())
                            throw new IllegalStateException("Service is unavailable");
                        view.reveal(button, expand, revision, result);
                        view.requireNavigationTarget(button, revision, result);
                        if (!expand) {
                            var descriptor = (ServiceViewDescriptor) button.getClientProperty(ServiceViewDescriptor.class);
                            var failure = view.select(button, descriptor);
                            if (failure != null) {
                                result.setError(failure);
                                return;
                            }
                            if (result.isCancelled()) return;
                            if (!view.isAttachedTo(project))
                                throw new IllegalStateException("Service view closed during selection");
                            if (view.active == button) {
                                if (activate) view.window.activate(null, false);
                                if (focus && !result.isCancelled() && view.active == button
                                        && view.isAttachedTo(project) && view.window.isVisible())
                                    button.requestFocusInWindow();
                            }
                        }
                        view.requestRefresh();
                        result.setResult(null);
                    } catch (RuntimeException | LinkageError failure) {
                        result.setError(failure);
                    }
                };
                if (SwingUtilities.isEventDispatchThread()) operation.run();
                else com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(operation);
                return result;
            }

            @Override public Promise<Void> select(Object value, Class<?> contributor, boolean activate, boolean focus) {
                return perform(value, contributor, false, activate, focus);
            }

            @Override public Promise<Void> expand(Object value, Class<?> contributor) {
                return perform(value, contributor, true, false, false);
            }

            @Override public Promise<Void> extract(Object value, Class<?> contributor) {
                return Promises.rejectedPromise(new UnsupportedOperationException("Service extraction is unavailable"));
            }
        };
    }

    private boolean isAttachedTo(Project owner) {
        return project == owner && !detached && !window.isDisposed()
                && ((WindowHost) window).serviceView == this;
    }

    private record ServiceMatch(JButton button, boolean exact) {}

    private JButton findService(Class<?> contributor, Object value) {
        searching = true;
        try {
            var service = java.util.Objects.requireNonNull(serviceOf(new Target(value)));
            var matches = new ArrayList<ServiceMatch>();
            collectMatches(tree, contributor, service, false, matches);
            var exact = uniqueMatch(matches, true);
            if (exact != null) return exact;
            matches.clear();
            // The local SDK lookup can descend into an unloaded branch. Materialize
            // the existing projection model without revealing any speculative rows.
            collectMatches(tree, contributor, service, true, matches);
            exact = uniqueMatch(matches, true);
            return exact != null ? exact : uniqueMatch(matches, false);
        } finally {
            searching = false;
        }
    }

    private static JButton uniqueMatch(List<ServiceMatch> matches, boolean exactOnly) {
        JButton result = null;
        for (var match : matches) {
            if (exactOnly && !match.exact()) continue;
            if (result != null) throw new IllegalStateException("Service selection is ambiguous");
            result = match.button();
        }
        return result;
    }

    private void collectMatches(JPanel panel, Class<?> contributor, Object service, boolean load,
                                List<ServiceMatch> matches) {
        for (var component : panel.getComponents()) {
            if (detached || window.isDisposed() || changed.get()) return;
            if (!(component instanceof JButton button)
                    || !(button.getClientProperty(Target.class) instanceof Target target)
                    || !(button.getClientProperty(Branch.class) instanceof Branch branch)
                    || (branch.parent() == null && !contributor.isInstance(target.value()))) continue;
            var candidate = serviceOf(target);
            if (candidate == service || (load && java.util.Objects.equals(candidate, service)))
                matches.add(new ServiceMatch(button, candidate == service));
            if (button.getClientProperty(BranchChildren.class) instanceof BranchChildren children) {
                if (load && remaining >= 0 && button.isEnabled()) children.load().run();
                collectMatches(children.panel(), contributor, service, load, matches);
            }
        }
    }

    private void requireNavigationTarget(JButton button, long revision, AsyncPromise<Void> result) {
        if (result.isCancelled()) throw new java.util.concurrent.CancellationException();
        if (project.isDisposed() || !isAttachedTo(project) || !selectionIsCurrent(revision) || changed.get()
                || !button.isEnabled() || nodes.get(button.getClientProperty(Branch.class)) != button)
            throw new IllegalStateException("Service view changed while revealing the path");
    }

    private void reveal(JButton button, boolean expand, long revision, AsyncPromise<Void> result) {
        requireNavigationTarget(button, revision, result);
        var path = new ArrayList<JButton>();
        var branch = (Branch) button.getClientProperty(Branch.class);
        for (var key = expand ? branch : branch.parent(); key != null; key = key.parent()) {
            var parent = nodes.get(key);
            if (parent == null || !parent.isEnabled())
                throw new IllegalStateException("Service path is unavailable");
            if (parent.getClientProperty(BranchChildren.class) instanceof BranchChildren children
                    && !children.panel().isVisible()) path.add(parent);
        }
        searching = true;
        try {
            // Lazy providers can publish a reset while their children are being read.
            // Prepare the whole path before changing the visible expansion state.
            for (int i = path.size() - 1; i >= 0; i--) {
                var parent = path.get(i);
                ((BranchChildren) parent.getClientProperty(BranchChildren.class)).load().run();
                requireNavigationTarget(button, revision, result);
            }
            requireNavigationTarget(button, revision, result);
            for (int i = path.size() - 1; i >= 0; i--) {
                var parent = path.get(i);
                showExpanded(parent, (BranchChildren) parent.getClientProperty(BranchChildren.class),
                             (Branch) parent.getClientProperty(Branch.class));
            }
        } finally {
            searching = false;
        }
    }

    private class ServicesPanel extends JPanel implements UiDataProvider {
        @Override public void uiDataSnapshot(DataSink sink) {
            sink.set(CommonDataKeys.PROJECT, project);
            sink.set(PlatformCoreDataKeys.CONTEXT_COMPONENT, this);
            sink.set(PlatformDataKeys.TOOL_WINDOW, window);
            sink.set(PlatformDataKeys.TOOL_WINDOW_ID, window.getId());
            sink.set(ServiceViewActionUtils.CONTRIBUTORS_KEY, java.util.Set.copyOf(providers));
        }
    }

    private static final class ContributorContext extends JPanel implements UiDataProvider, DataProvider {
        private final ServiceViewDescriptor descriptor;
        private final DataProvider data;

        ContributorContext(ServiceViewDescriptor descriptor, JComponent content) {
            this.descriptor = descriptor;
            data = descriptor.getDataProvider();
            add(content);
        }

        @Override public Object getData(String id) { return data == null ? null : data.getData(id); }
        @Override public void uiDataSnapshot(DataSink sink) { descriptor.uiDataSnapshot(sink); }
    }

    private static final class SelectionLifetime {
        private volatile boolean current = true;

        boolean isCurrent() { return current; }
        void invalidate() { current = false; }
    }

    /** Runs the remover of the selected service after confirmation, as the platform delete provider does. */
    private final class Remover implements com.intellij.ide.DeleteProvider {
        private final ServiceViewDescriptor descriptor;
        private final SelectionLifetime lifetime;

        Remover(ServiceViewDescriptor descriptor, SelectionLifetime lifetime) {
            this.descriptor = descriptor;
            this.lifetime = lifetime;
        }

        @Override public boolean canDeleteElement(DataContext context) {
            return lifetime.isCurrent() && descriptor.getRemover() != null;
        }

        @Override public void deleteElement(DataContext context) {
            var remover = lifetime.isCurrent() ? descriptor.getRemover() : null;
            if (remover == null) return;
            int answer = com.intellij.openapi.ui.Messages.showYesNoDialog(project,
                    "Delete " + label(descriptor) + "?", "Delete", "Delete", "Cancel", null);
            // The selection can change while the confirmation is open.
            if (answer == com.intellij.openapi.ui.Messages.YES && lifetime.isCurrent()) remover.run();
        }
    }

    private final class SelectionPanel extends ServicesPanel implements DataProvider {
        private final SelectionLifetime lifetime = new SelectionLifetime();
        private final Object value;
        private final Branch branch;
        private final DataProvider extra;
        private final ServiceViewDescriptor descriptor;

        SelectionPanel(Target target, Branch branch, ServiceViewDescriptor descriptor) {
            value = serviceOf(target);
            this.branch = branch;
            this.descriptor = descriptor;
            extra = descriptor.getDataProvider();
        }

        public Object getData(String id) { return extra == null ? null : extra.getData(id); }

        public void uiDataSnapshot(DataSink sink) {
            descriptor.uiDataSnapshot(sink);
            super.uiDataSnapshot(sink);
            if (value != null) {
                sink.set(PlatformCoreDataKeys.SELECTED_ITEM, value);
                sink.set(PlatformCoreDataKeys.SELECTED_ITEMS, new Object[]{value});
                sink.set(com.intellij.openapi.application.ServiceActionExecution.SELECTION_KEY, branch);
                sink.set(com.intellij.openapi.application.ServiceActionExecution.CONFIRMATION_SELECTION,
                         lifetime::isCurrent);
            }
            sink.lazy(CommonDataKeys.NAVIGATABLE_ARRAY, () -> {
                var navigatable = lifetime.isCurrent() ? descriptor.getNavigatable() : null;
                return navigatable == null ? null : new com.intellij.pom.Navigatable[]{navigatable};
            });
            if (descriptor.getRemover() != null)
                sink.set(PlatformDataKeys.DELETE_ELEMENT_PROVIDER, new Remover(descriptor, lifetime));
        }
    }

    boolean isSelectionToolbar(Component component) {
        return toolbar != null && component == toolbar;
    }

    private SwingActionToolbar serviceToolbar(ActionGroup group, JComponent target) {
        var bar = new SwingActionToolbar(ActionPlaces.SERVICES_TOOLBAR, group, true) {
            @Override public void updateActionsImmediately() {
                try { super.updateActionsImmediately(); }
                catch (RuntimeException | LinkageError failure) {
                    removeAll();
                    add(error(diagnostic("Service toolbar", failure), 0));
                }
            }
        };
        bar.setTargetComponent(target);
        return bar;
    }

    private SwingActionToolbar menu;
    private JToggleButton menuToggle;
    private ActionGroup nativeMenuGroup;
    private SelectionPanel nativeMenuContext;
    private ServiceActionMenu nativeMenu;
    private long nativeMenuRevision;

    private void addMenu(ActionGroup group, SelectionPanel panel) {
        if (group == null) return;
        nativeMenuGroup = group;
        nativeMenuContext = panel;
        menu = new SwingActionToolbar(ActionPlaces.SERVICES_POPUP, group, false, true) {};
        menu.setTargetComponent(panel);
        menu.setVisible(false);
        menuToggle = new JToggleButton("Service actions");
        var controls = menu;
        var toggle = menuToggle;
        toggle.addActionListener(event -> controls.setVisible(toggle.isSelected()));
        panel.add(toggle);
        panel.add(controls);
    }

    private static String label(ServiceViewDescriptor descriptor) {
        return label(descriptor.getPresentation());
    }

    // The tree can request a presentation that depends on the state of its row.
    private String label(ServiceViewDescriptor descriptor, Branch branch, boolean leaf) {
        boolean open = expanded.contains(branch) || restoring.contains(branch);
        return label(descriptor.getCustomPresentation(OPTIONS, new ServiceViewItemState(false, open, leaf, false)));
    }

    private static final ServiceViewOptions OPTIONS = () -> true;

    private static String label(com.intellij.navigation.ItemPresentation presentation) {
        if (presentation instanceof com.intellij.ide.projectView.PresentationData data)
            return data.getDisplayText();
        return presentation.getPresentableText();
    }

    private void clearDetails() {
        selectionProjected = false;
        if (selectionLifetime != null) selectionLifetime.invalidate();
        selectionLifetime = null;
        closeNativeMenu();
        nativeMenuGroup = null;
        nativeMenuContext = null;
        if (toolbar != null) toolbar.setEnabled(false);
        toolbar = null;
        if (menu != null) menu.setEnabled(false);
        menu = null;
        menuToggle = null;
        details.removeAll();
    }

    ServiceActionMenu nativeMenu() { return nativeMenu; }

    void closeNativeMenu() {
        nativeMenu = null;
        nativeMenuRevision++;
    }

    private boolean nativeMenuContextIsCurrent(long menuRevision, long selectionVersion,
                                                JButton target, SelectionPanel context) {
        return nativeMenuRevision == menuRevision && selectionIsCurrent(selectionVersion)
                && active == target && nativeMenuContext == context && nativeMenu == null && !changed.get();
    }

    void finishNativeMenu(long token, int command) {
        var current = nativeMenu;
        if (current == null || current.token != token) return;
        var target = active;
        var context = nativeMenuContext;
        closeNativeMenu();
        long menuRevision = nativeMenuRevision;
        long selectionVersion = selectionRevision;
        if (command >= 0) current.invoke(command,
                () -> nativeMenuContextIsCurrent(menuRevision, selectionVersion, target, context));
    }

    private void openNativeMenu(JButton button, ServiceViewDescriptor descriptor) {
        closeNativeMenu();
        if (active != button) select(button, descriptor);
        if (active != button || nativeMenuGroup == null) return;
        var panel = nativeMenuContext;
        var revision = selectionRevision;
        var menuRevision = nativeMenuRevision;
        java.util.function.BooleanSupplier current =
                () -> nativeMenuContextIsCurrent(menuRevision, revision, button, panel);
        if (!current.getAsBoolean()) return;
        var candidate = new ServiceActionMenu(MENU_SEQUENCE.incrementAndGet(), nativeMenuGroup,
                () -> com.intellij.ide.DataManager.getInstance().getDataContext(panel), current);
        if (current.getAsBoolean()) nativeMenu = candidate;
    }
    private int remaining;
    private boolean searching;
    private boolean rebuilding;
    private JButton active;
    private record Branch(Branch parent, String provider, String id, int occurrence) {}
    private record BranchChildren(JPanel panel, Runnable load) {}
    private final java.util.Map<Branch, JButton> nodes = new java.util.HashMap<>();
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
        project.getMessageBus().connect(owner).subscribe(ServiceEventListener.TOPIC, event -> requestRefresh());
        var appBus = ApplicationManager.getApplication().getMessageBus();
        appBus.connect(owner).subscribe(RemoteServerListener.TOPIC, new RemoteServerListener() {
            @Override public void serverAdded(RemoteServer<?> server) { requestRefresh(); }
            @Override public void serverRemoved(RemoteServer<?> server) { requestRefresh(); }
            @Override public void serverChanged(RemoteServer<?> server) { requestRefresh(); }
        });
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
        WindowPool.setServiceContributors(providers);
        var root = new ServicesPanel();
        var refresh = new JButton("Refresh");
        refresh.addActionListener(event -> refresh(false));
        root.add(mark(refresh, Role.REFRESH, 0));
        try {
            var actions = ActionManager.getInstance();
            var options = actions.getPlatformActionGroup("ServiceView.ViewOptions", "View options");
            if (options != null) root.add(serviceToolbar(new DefaultActionGroup(options), root));
        } catch (RuntimeException | LinkageError failure) {
            root.add(error(diagnostic("Service view options", failure), 0));
        }
        root.add(tree);
        root.add(mark(new JSeparator(), Role.DETAILS, 0));
        root.add(details);
        refresh(false);
        owner.addContent(ContentFactory.getInstance().createContent(root, "Services", false));
        host.serviceView = this;
        host.hasPendingUpdates = this::modelUpdatePending;
        host.invalidateControls = this::applyChanges;
        host.beforeSnapshot = this::applyChanges;
        Disposer.register(owner, () -> {
            detached = true;
            changed.set(false);
            if (host.serviceView == this) {
                host.serviceView = null;
                host.hasPendingUpdates = () -> false;
                host.invalidateControls = () -> false;
                host.beforeSnapshot = () -> {};
            }
            active = null;
            nodes.clear();
            contributorContexts.clear();
            tree.removeAll();
        });
    }

    boolean modelUpdatePending() { return !detached && changed.get(); }

    void requestRefresh() {
        if (!detached) changed.set(true);
    }

    private boolean applyChanges() {
        if (detached || searching || rebuilding || !changed.getAndSet(false)) return false;
        refresh(true);
        return true;
    }

    private void refresh(boolean preserveSelection) {
        if (searching || rebuilding) {
            requestRefresh();
            return;
        }
        closeNativeMenu();
        if (!preserveSelection) changed.set(false);
        List<Object> path = preserveSelection && active != null ? occurrencePath(active) : List.of();
        boolean retain = !path.isEmpty() && uniqueOccurrence(path) == active;
        restoring = java.util.Set.copyOf(expanded);
        expanded.clear();
        rebuilding = true;
        try {
            if (!retain) {
                active = null;
                deselect();
            }
            rebuildTree();
            if (retain && !detached) {
                var current = uniqueOccurrence(path);
                if (current != null && retainsService(current) && !detached && !window.isDisposed()) {
                    active = current;
                    current.setSelected(true);
                } else {
                    deselect();
                }
            }
        } finally {
            rebuilding = false;
            restoring = java.util.Set.of();
        }
    }

    private boolean retainsService(JButton button) {
        try {
            return selectedService != null
                    && serviceOf((Target) button.getClientProperty(Target.class)) == selectedService;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    // Branch keys locate nodes within one tree. Only live provider objects can
    // identify the same occurrence across trees, including its contributors.
    private List<Object> occurrencePath(JButton button) {
        var path = new ArrayList<Object>();
        var branch = (Branch) button.getClientProperty(Branch.class);
        for (var cursor = branch; cursor != null; cursor = cursor.parent()) {
            var node = nodes.get(cursor);
            if (node == null || !(node.getClientProperty(Target.class) instanceof Target target)) return List.of();
            path.add(target.value());
        }
        return path;
    }

    private boolean matchesOccurrence(JButton button, List<Object> path) {
        int index = 0;
        var branch = (Branch) button.getClientProperty(Branch.class);
        for (var cursor = branch; cursor != null; cursor = cursor.parent()) {
            var node = nodes.get(cursor);
            if (index == path.size() || node == null
                    || !(node.getClientProperty(Target.class) instanceof Target target)
                    || target.value() != path.get(index)) return false;
            index++;
        }
        return index == path.size();
    }

    private JButton uniqueOccurrence(List<Object> path) {
        JButton match = null;
        for (var node : nodes.values()) {
            if (!matchesOccurrence(node, path)) continue;
            if (match != null) return null;
            match = node;
        }
        if (match == null || !match.isEnabled()) return null;
        var branch = (Branch) match.getClientProperty(Branch.class);
        for (var parent = branch.parent(); parent != null; parent = parent.parent()) {
            if (!expanded.contains(parent)) return null;
        }
        return match;
    }

    private void deselect() {
        long revision = ++selectionRevision;
        clearDetails();
        var previous = selection;
        selection = null;
        selectedService = null;
        if (previous != null) {
            try { previous.onNodeUnselected(); }
            catch (Exception | LinkageError error) {
                if (selectionIsCurrent(revision)) details.add(error(diagnostic("Selection", error), 0));
            }
        }
    }

    private void rebuildTree() {
        active = null;
        nodes.clear();
        tree.removeAll();
        contributorContexts.clear();
        remaining = 210;
        if (!servers.isEmpty()) tree.add(mark(new JLabel("The plugin may contact the server."), Role.NOTICE, 0));
        for (ServerType<?> server : servers) {
            try { tree.add(mark(new JLabel(server.getPresentableName()), Role.TYPE, 0)); }
            catch (Exception | LinkageError error) { tree.add(error(diagnostic(server.getId(), error), 0)); }
        }
        for (String failure : failures) tree.add(error(failure, 0));
        var siblings = new java.util.HashMap<Branch, Integer>();
        for (var provider : providers) {
            try {
                var descriptor = provider.getViewDescriptor(project);
                if (!descriptor.isVisible()) continue;
                var title = label(descriptor);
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

    private void identify(JButton button, Branch branch, Target target) {
        nodes.put(branch, button);
        button.putClientProperty(Target.class, target);
        button.putClientProperty(Branch.class, branch);
    }

    private boolean unambiguous(Branch key) {
        for (var cursor = key; cursor != null; cursor = cursor.parent()) {
            if (cursor.occurrence() != 1 || nodes.containsKey(
                    new Branch(cursor.parent(), cursor.provider(), cursor.id(), 2))) return false;
        }
        return true;
    }

    java.util.function.IntConsumer retainedCommand(AbstractButton button, java.util.function.IntConsumer click) {
        var bar = toolbar;
        var service = selectedService;
        if (bar == null || button.getParent() != bar || !button.isEnabled() || service == null
                || active == null || !(active.getClientProperty(Branch.class) instanceof Branch key)
                || !unambiguous(key)) return null;
        return mode -> {
            if (mode != 0 || toolbar != bar || selectedService != service || active == null
                    || nodes.get(key) != active || !unambiguous(key) || !bar.retainsCommand(button)) return;
            if (toolbar == bar && selectedService == service && nodes.get(key) == active && !changed.get()) {
                click.accept(0);
            }
        };
    }

    // Providers can publish a reset after the frame is sent but before the click arrives.
    // Only navigation may be rebound. A command, including a double click, must never be
    // sent to another service that happened to take the same index.
    java.util.function.IntConsumer navigation(JButton button, Row row) {
        if (!(button.getClientProperty(Branch.class) instanceof Branch key)
                || !unambiguous(key) || !button.isEnabled()) return null;
        var path = occurrencePath(button);
        if (path.isEmpty()) return null;
        boolean wasExpanded = expanded.contains(key);
        return mode -> {
            var current = nodes.get(key);
            if (current == null || !current.isEnabled() || !unambiguous(key)
                    || !row.equals(current.getClientProperty(Row.class))
                    || !matchesOccurrence(current, path)) return;
            if (mode == 0 && row.role() == Role.BRANCH) {
                if (expanded.contains(key) == wasExpanded) current.doClick(0);
            } else if (mode == 1 || (mode == 0 && row.role() == Role.ITEM)) {
                if (current.getClientProperty(ServiceViewDescriptor.class) instanceof ServiceViewDescriptor descriptor)
                    select(current, descriptor);
            }
        };
    }

    private void addBranch(JPanel panel, String label, ServiceViewContributor<?> provider, ServiceViewDescriptor descriptor, int depth,
                           Branch parent, java.util.Map<Branch, Integer> siblings) {
        var branch = branchKey(label, provider, descriptor, parent, siblings);
        if (parent == null) contributorContexts.put(branch, descriptor);
        var toggle = mark(new JButton(label(descriptor, branch, false)), Role.BRANCH, depth);
        identify(toggle, branch, new Target(provider));
        var childPanel = new JPanel();
        childPanel.setVisible(false);
        var children = new BranchChildren(childPanel, () -> {
            if (childPanel.getComponentCount() == 0) populate(childPanel, provider, depth + 1, branch);
        });
        toggle.putClientProperty(BranchChildren.class, children);
        toggle.addActionListener(event -> setExpanded(toggle, children, !childPanel.isVisible()));
        bind(toggle, descriptor);
        panel.add(toggle);
        panel.add(childPanel);
        // Restore expansion without replaying selection, activation or server actions.
        if (restoring.contains(branch)) setExpanded(toggle, children, true);
    }

    private void setExpanded(JButton toggle, BranchChildren children, boolean expand) {
        if (children.panel().isVisible() == expand) return;
        var branch = (Branch) toggle.getClientProperty(Branch.class);
        if (expand) {
            children.load().run();
            if (detached || window.isDisposed() || nodes.get(branch) != toggle) return;
            showExpanded(toggle, children, branch);
        } else {
            expanded.remove(branch);
            clearHiddenSelection(branch);
            toggle.putClientProperty("expanded", false);
            children.panel().setVisible(false);
        }
    }

    private void showExpanded(JButton toggle, BranchChildren children, Branch branch) {
        expanded.add(branch);
        toggle.putClientProperty("expanded", true);
        children.panel().setVisible(true);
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
            var siblings = new java.util.HashMap<Branch, Integer>();
            for (T entry : entries) {
                if (--remaining < 0) { panel.add(error("Service list truncated", depth)); break; }
                var descriptor = provider.getServiceDescriptor(project, entry);
                if (!descriptor.isVisible()) continue;
                String label = label(descriptor);
                if (entry instanceof ServiceViewContributor<?> nested) addBranch(panel, label, nested, descriptor, depth, parent, siblings);
                else {
                    var branch = branchKey(label, provider, descriptor, parent, siblings);
                    var button = new JButton(label(descriptor, branch, true));
                    identify(button, branch, new Target(entry));
                    button.addActionListener(event -> select(button, descriptor));
                    bind(button, descriptor);
                    panel.add(mark(button, Role.ITEM, depth));
                }
            }
            if (panel.getComponentCount() == 0) panel.add(mark(new JLabel("No services"), Role.EMPTY, depth));
        } catch (Exception | LinkageError error) {
            panel.add(error(diagnostic(provider.getClass().getName(), error), depth));
        }
    }

    private void bind(JButton button, ServiceViewDescriptor descriptor) {
        button.putClientProperty(ServiceViewDescriptor.class, descriptor);
        // The frame protocol dispatches explicit selection independently from navigation promises.
        button.putClientProperty("select", (Runnable) () -> select(button, descriptor));
        button.putClientProperty("menu", (Runnable) () -> {
            if (active != button) select(button, descriptor);
            if (menuToggle != null && !menuToggle.isSelected()) menuToggle.doClick(0);
        });
        button.putClientProperty("native-menu", (Runnable) () -> openNativeMenu(button, descriptor));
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

    private Throwable select(JButton button, ServiceViewDescriptor descriptor) {
        return active != button || !selectionProjected ? changeSelection(button, descriptor) : null;
    }

    private boolean selectionIsCurrent(long revision) {
        return !detached && selectionRevision == revision && !window.isDisposed();
    }

    private Throwable changeSelection(JButton button, ServiceViewDescriptor descriptor) {
        long revision = ++selectionRevision;
        if (active != null) active.setSelected(false);
        active = button;
        active.setSelected(true);
        clearDetails();
        try {
            var previous = selection;
            selection = null;
            selectedService = null;
            if (previous != null) previous.onNodeUnselected();
            if (!selectionIsCurrent(revision) || descriptor == null) return null;
            selection = descriptor;
            var target = (Target) button.getClientProperty(Target.class);
            selectedService = serviceOf(target);
            descriptor.onNodeSelected(target == null ? List.of() : List.of(target.value()));
            if (!selectionIsCurrent(revision)) return null;
            SelectionPanel panel;
            try {
                var branch = (Branch) button.getClientProperty(Branch.class);
                panel = new SelectionPanel(target, branch, descriptor);
                if (!selectionIsCurrent(revision)) return null;
                selectionLifetime = panel.lifetime;
                while (branch != null && branch.parent() != null) branch = branch.parent();
                var contributor = contributorContexts.get(branch);
                JComponent content = contributor == null || contributor == descriptor
                        ? panel : new ContributorContext(contributor, panel);
                if (!selectionIsCurrent(revision)) return null;
                var actions = descriptor.getToolbarActions();
                if (!selectionIsCurrent(revision)) return null;
                var popup = descriptor.getPopupActions();
                if (!selectionIsCurrent(revision)) return null;
                if (actions != null) {
                    var bar = serviceToolbar(actions, panel);
                    toolbar = bar;
                    panel.add(bar);
                }
                addMenu(popup, panel);
                details.add(content);
            } catch (Exception | LinkageError failure) {
                if (!selectionIsCurrent(revision)) return null;
                details.add(error(diagnostic("Service toolbar", failure), 0));
                panel = null;
            }
            JComponent view = descriptor.isContentPartVisible() ? descriptor.getContentComponent() : null;
            if (!selectionIsCurrent(revision)) return null;
            if (view != null) (panel == null ? details : panel).add(view);
            selectionProjected = true;
        } catch (Exception | LinkageError failure) {
            if (selectionIsCurrent(revision)) {
                clearDetails();
                details.add(error(diagnostic("Service details", failure), 0));
                return failure;
            }
        }
        return null;
    }
}
