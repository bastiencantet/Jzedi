package potpourri;

import com.intellij.execution.services.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.*;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import com.intellij.remoteServer.configuration.RemoteServer;
import com.intellij.ui.content.ContentFactory;
import java.util.ArrayList;
import java.util.List;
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
    private int remaining;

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
        WindowHost host = (WindowHost) window;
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
        refresh.addActionListener(event -> refresh());
        root.add(refresh);
        root.add(tree);
        root.add(new JSeparator());
        root.add(details);
        refresh();
        window.getContentManager().addContent(ContentFactory.getInstance().createContent(root, "Services", false));
    }

    private void refresh() {
        tree.removeAll();
        details.removeAll();
        if (selection != null) {
            try { selection.onNodeUnselected(); }
            catch (Exception | LinkageError error) { details.add(new JLabel(diagnostic("Selection", error))); }
            selection = null;
        }
        remaining = 210;
        if (!servers.isEmpty()) tree.add(new JLabel("Session only. Adding a configuration uses plugin defaults and may contact the server."));
        for (ServerType<?> server : servers) {
            try { tree.add(new JLabel("Server type · " + server.getPresentableName() + " (" + server.getId() + ")")); }
            catch (Exception | LinkageError error) { tree.add(new JLabel(diagnostic(server.getId(), error))); }
        }
        for (String failure : failures) tree.add(new JLabel(failure));
        for (var provider : providers) {
            try {
                var descriptor = provider.getViewDescriptor(project);
                var title = descriptor.getPresentation().getPresentableText();
                addBranch(tree, title, provider, 0);
            } catch (Exception | LinkageError error) {
                tree.add(new JLabel(diagnostic(provider.getClass().getName(), error)));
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
                    refresh();
                    if (failure != null) details.add(new JLabel(failure));
                });
                tree.add(button);
            } catch (Exception | LinkageError error) { tree.add(new JLabel(diagnostic(type.getId(), error))); }
        }
    }

    private void addBranch(JPanel panel, String label, ServiceViewContributor<?> provider, int depth) {
        var toggle = new JButton("▸ " + label);
        var children = new JPanel();
        children.setVisible(false);
        toggle.addActionListener(event -> {
            boolean expand = !children.isVisible();
            if (expand && children.getComponentCount() == 0) populate(children, provider, depth + 1);
            toggle.setText((expand ? "▾ " : "▸ ") + label);
            children.setVisible(expand);
        });
        panel.add(toggle);
        panel.add(children);
    }

    private <T> void populate(JPanel panel, ServiceViewContributor<T> provider, int depth) {
        try {
            if (depth > 12) { panel.add(new JLabel("Maximum service depth reached")); return; }
            var entries = provider.getServices(project);
            if (entries.isEmpty()) panel.add(new JLabel("No services"));
            for (T entry : entries) {
                if (--remaining < 0) { panel.add(new JLabel("Service list truncated")); break; }
                var descriptor = provider.getServiceDescriptor(project, entry);
                String label = "  ".repeat(depth) + descriptor.getPresentation().getPresentableText();
                if (entry instanceof ServiceViewContributor<?> nested) addBranch(panel, label, nested, depth);
                else {
                    var button = new JButton(label);
                    button.addActionListener(event -> select(descriptor));
                    panel.add(button);
                }
            }
        } catch (Exception | LinkageError error) {
            panel.add(new JLabel(diagnostic(provider.getClass().getName(), error)));
        }
    }

    private void select(ServiceViewDescriptor descriptor) {
        details.removeAll();
        try {
            if (selection != null) selection.onNodeUnselected();
            selection = descriptor;
            selection.onNodeSelected();
            JComponent view = selection.getContentComponent();
            details.add(view == null ? new JLabel(selection.getPresentation().getPresentableText()) : view);
        } catch (Exception | LinkageError error) {
            details.add(new JLabel(diagnostic("Service details", error)));
        }
    }
}
