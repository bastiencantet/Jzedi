package com.intellij.remoteServer.configuration;
import com.intellij.remoteServer.ServerType;
import com.intellij.openapi.application.ApplicationManager;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** In-memory registrations scoped to the current plugin session. */
public final class RemoteServersManager {
    private final List<RemoteServer<?>> servers = new CopyOnWriteArrayList<>();
    public static RemoteServersManager getInstance() {
        return ApplicationManager.getApplication().getService(RemoteServersManager.class);
    }
    public List<RemoteServer<?>> getServers() { return List.copyOf(servers); }
    @SuppressWarnings("unchecked")
    public <C extends ServerConfiguration> List<RemoteServer<C>> getServers(ServerType<C> type) {
        return servers.stream().filter(s -> s.getType() == type).map(s -> (RemoteServer<C>)s).toList();
    }
    public <C extends ServerConfiguration> RemoteServer<C> createServer(ServerType<C> type) {
        String base = type.getPresentableName();
        var names = servers.stream().map(RemoteServer::getName).collect(java.util.stream.Collectors.toSet());
        String name = base;
        for (int i = 2; names.contains(name); i++) name = base + " (" + i + ")";
        return createServer(type, name);
    }
    public <C extends ServerConfiguration> RemoteServer<C> createServer(ServerType<C> type, String name) {
        C config = type.createDefaultConfiguration();
        return new RemoteServer<>() {
            private final java.util.UUID id = java.util.UUID.randomUUID();
            public java.util.UUID getUniqueId() { return id; }
            private volatile String displayName = java.util.Objects.requireNonNull(name);
            public String getName() { return displayName; }
            public void setName(String value) { displayName = java.util.Objects.requireNonNull(value); }
            public C getConfiguration() { return config; }
            public ServerType<C> getType() { return type; }
        };
    }
    private RemoteServerListener events() {
        return ApplicationManager.getApplication().getMessageBus().syncPublisher(RemoteServerListener.TOPIC);
    }
    public void addServer(RemoteServer<?> server) { servers.add(server); events().serverAdded(server); }
    public void removeServer(RemoteServer<?> server) { if (servers.remove(server)) events().serverRemoved(server); }
}
