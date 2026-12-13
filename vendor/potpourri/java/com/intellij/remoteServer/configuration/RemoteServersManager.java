package com.intellij.remoteServer.configuration;
import com.intellij.remoteServer.ServerType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.ConfigurationException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Registrations scoped to the plugin, with opt-in persistence for Docker settings. */
public final class RemoteServersManager {
    private final List<RemoteServer<?>> servers = new CopyOnWriteArrayList<>();
    private final List<ExternalServerId> externalIds = new ArrayList<>();
    private record ExternalServerId(WeakReference<RemoteServer<?>> server, UUID id) {}
    private DockerServerSettings docker;
    private ServerType<?> dockerType;

    public static RemoteServersManager getInstance() {
        return ApplicationManager.getApplication().getService(RemoteServersManager.class);
    }
    public List<RemoteServer<?>> getServers() { return List.copyOf(servers); }
    @SuppressWarnings("unchecked")
    public synchronized <C extends ServerConfiguration> List<RemoteServer<C>> getServers(ServerType<C> type) {
        restoreDocker(type);
        return servers.stream().filter(s -> s.getType() == type).map(s -> (RemoteServer<C>)s).toList();
    }
    @SuppressWarnings("unchecked")
    public synchronized <C extends ServerConfiguration> RemoteServer<C> findByName(String name, ServerType<C> type) {
        Objects.requireNonNull(name);
        Objects.requireNonNull(type);
        restoreDocker(type);
        for (var server : servers) {
            if (server.getType().equals(type) && name.equals(server.getName())) {
                return (RemoteServer<C>) server;
            }
        }
        return null;
    }

    public synchronized UUID getId(RemoteServer<?> server) {
        Objects.requireNonNull(server);
        if (server instanceof ManagedServer<?> managed) return managed.id;
        // An external implementation may use the SDK default getUniqueId(),
        // which delegates here. Identify it by object identity without owning it.
        UUID id = null;
        for (var entry = externalIds.iterator(); entry.hasNext();) {
            var known = entry.next();
            var candidate = known.server().get();
            if (candidate == null) entry.remove();
            else if (candidate == server) id = known.id();
        }
        if (id == null) {
            id = UUID.randomUUID();
            externalIds.add(new ExternalServerId(new WeakReference<>(server), id));
        }
        return id;
    }

    @SuppressWarnings("unchecked")
    public <C extends ServerConfiguration> RemoteServer<C> findById(UUID id) {
        Objects.requireNonNull(id);
        for (var server : servers) {
            if (id.equals(getId(server))) return (RemoteServer<C>) server;
        }
        return null;
    }

    public synchronized <C extends ServerConfiguration> RemoteServer<C> createServer(ServerType<C> type) {
        restoreDocker(type);
        String base = type.getPresentableName();
        var names = servers.stream().map(RemoteServer::getName).collect(java.util.stream.Collectors.toSet());
        String name = base;
        for (int i = 2; names.contains(name); i++) name = base + " (" + i + ")";
        return createServer(type, name);
    }
    public synchronized <C extends ServerConfiguration> RemoteServer<C> createServer(ServerType<C> type, String name) {
        restoreDocker(type);
        return createServer(type, name, UUID.randomUUID());
    }
    private <C extends ServerConfiguration> RemoteServer<C> createServer(ServerType<C> type, String name, UUID id) {
        return new ManagedServer<>(type, type.createDefaultConfiguration(), name, id);
    }

    private static final class ManagedServer<C extends ServerConfiguration> implements RemoteServer<C> {
        private final ServerType<C> type;
        private final C configuration;
        private final UUID id;
        private volatile String name;

        private ManagedServer(ServerType<C> type, C configuration, String name, UUID id) {
            this.type = type;
            this.configuration = configuration;
            this.id = id;
            this.name = Objects.requireNonNull(name);
        }

        public UUID getUniqueId() { return id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = Objects.requireNonNull(name); }
        public C getConfiguration() { return configuration; }
        public ServerType<C> getType() { return type; }
    }

    private <C extends ServerConfiguration> void restoreDocker(ServerType<C> type) {
        if (dockerType != null || !DockerServerSettings.supports(type)) return;
        var state = DockerServerSettings.open();
        if (state == null) return;
        try {
            var restored = new ArrayList<RemoteServer<C>>();
            for (var entry : state.load()) {
                var server = createServer(type, entry.getAttributeValue("name"),
                        UUID.fromString(entry.getAttributeValue("id")));
                state.restore(server.getConfiguration(), entry);
                restored.add(server);
            }
            servers.addAll(restored);
            docker = state;
            dockerType = type;
        } catch (Exception error) {
            throw new IllegalStateException("Could not load Docker connection settings", error);
        }
    }

    /** Called only after a settings form successfully applies. */
    public synchronized void saveSettings() throws ConfigurationException {
        if (docker == null) return;
        try {
            docker.save(servers.stream().filter(server -> server.getType() == dockerType).toList());
        } catch (java.io.IOException error) {
            throw new ConfigurationException("Could not save Docker connections. " + error.getMessage());
        } catch (ReflectiveOperationException | IllegalArgumentException error) {
            throw new ConfigurationException("Could not save the Docker connection settings");
        }
    }

    private RemoteServerListener events() {
        return ApplicationManager.getApplication().getMessageBus().syncPublisher(RemoteServerListener.TOPIC);
    }
    public void addServer(RemoteServer<?> server) { servers.add(server); events().serverAdded(server); }
    public void removeServer(RemoteServer<?> server) { if (servers.remove(server)) events().serverRemoved(server); }
}
