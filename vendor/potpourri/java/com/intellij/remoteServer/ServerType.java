package com.intellij.remoteServer;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.remoteServer.configuration.ServerConfiguration;

public abstract class ServerType<C extends ServerConfiguration> {
    public static final ExtensionPointName<ServerType<?>> EP_NAME = new ExtensionPointName<>("com.intellij.remoteServer.type");
    private final String id;
    protected ServerType(String id) { this.id = id; }
    public String getId() { return id; }
    public abstract String getPresentableName();
    public abstract C createDefaultConfiguration();
}
