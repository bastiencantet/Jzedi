package demo;

import com.intellij.execution.services.*;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.ServerConfiguration;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Path;
import java.util.List;
import javax.swing.*;

public class Inventory implements ServiceViewContributor<String> {
    private static final DataKey<String> INVENTORY_CONTEXT = DataKey.create("fixture.inventory.context");
    private static final Key<Integer> MENU_CALLS = Key.create("fixture.inventory.menu.calls");
    private final boolean observeMenu;

    public Inventory() { this(false); }

    private Inventory(boolean observeMenu) { this.observeMenu = observeMenu; }

    /** Selected only by the retirement test's private copy of the demo descriptor. */
    public static final class MenuRetirement extends Inventory {
        public MenuRetirement() { super(true); }
    }

    public static final class Local extends ServerType<ServerConfiguration> {
        public Local() { super("local"); }
        public String getPresentableName() { return "Local engine"; }
        public ServerConfiguration createDefaultConfiguration() { return new ServerConfiguration() {}; }
    }
    public ServiceViewDescriptor getViewDescriptor(Project project) {
        return new SimpleServiceViewDescriptor(project.getName(), null) {
            @Override public void uiDataSnapshot(DataSink sink) {
                sink.set(INVENTORY_CONTEXT, project.getName());
            }
        };
    }
    public List<String> getServices(Project project) {
        var type = ServerType.EP_NAME.findExtension(Local.class);
        var manager = RemoteServersManager.getInstance();
        if (manager.getServers(type).isEmpty()) manager.addServer(manager.createServer(type, type.getId()));
        return manager.getServers(type).stream().map(server -> server.getName()).toList();
    }
    public ServiceViewDescriptor getServiceDescriptor(Project project, String service) {
        return new SimpleServiceViewDescriptor(service, null) {
            boolean active;
            final JLabel menuCalls = observeMenu ? new JLabel(menuCallLabel()) : null;

            private int menuCallCount() {
                Integer count = project.getUserData(MENU_CALLS);
                return count == null ? 0 : count;
            }

            private String menuCallLabel() { return "Inventory menu calls: " + menuCallCount(); }

            public void onNodeSelected() { active = true; }
            @Override public ActionGroup getToolbarActions() {
                return new DefaultActionGroup(new AnAction() {
                    @Override public void update(AnActionEvent event) {
                        var context = event.getData(INVENTORY_CONTEXT);
                        event.getPresentation().setEnabledAndVisible(context != null);
                        if (context != null) event.getPresentation().setText("Inventory action for " + context);
                    }
                    @Override public void actionPerformed(AnActionEvent event) {
                        if (menuCalls == null || !event.isFromContextMenu()) return;
                        if (event.getProject() != project)
                            throw new IllegalStateException("Inventory action used another project");
                        int count = menuCallCount() + 1;
                        var clipboard = CopyPasteManager.getInstance();
                        if (count == 1 && clipboard.getContents() != null)
                            throw new IllegalStateException("Inventory read another window's clipboard");
                        project.putUserData(MENU_CALLS, count);
                        menuCalls.setText(menuCallLabel());
                        String root = project.getBasePath();
                        if (root != null) {
                            String identity = "inventory:" + Path.of(root).getFileName() + ":" + count;
                            clipboard.setContents(new StringSelection(identity));
                        }
                    }
                });
            }
            public JComponent getContentComponent() {
                var selected = new JLabel(active ? "Selected " + service : "Not selected");
                if (menuCalls == null) return selected;
                var details = new JPanel();
                details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
                details.add(selected);
                details.add(menuCalls);
                return details;
            }
        };
    }
}
