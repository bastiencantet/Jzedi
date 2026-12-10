package com.intellij.remoteServer.configuration;
import com.intellij.remoteServer.ServerType;
public interface RemoteServer<C extends ServerConfiguration> {
    String getName();
    void setName(String name);
    java.util.UUID getUniqueId();
    ServerType<C> getType();
    C getConfiguration();
}
