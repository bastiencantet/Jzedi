package demo;

import com.intellij.execution.services.*;
import com.intellij.openapi.project.Project;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.ServerConfiguration;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import java.util.List;
import javax.swing.*;

public final class Inventory implements ServiceViewContributor<String> {
    public static final class Local extends ServerType<ServerConfiguration> {
        public Local() { super("local"); }
        public String getPresentableName() { return "Local engine"; }
        public ServerConfiguration createDefaultConfiguration() { return new ServerConfiguration() {}; }
    }
    public ServiceViewDescriptor getViewDescriptor(Project project) {
        return new SimpleServiceViewDescriptor(project.getName(), null);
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
            public void onNodeSelected() { active = true; }
            public JComponent getContentComponent() {
                return new JLabel(active ? "Selected " + service : "Not selected");
            }
        };
    }
}
