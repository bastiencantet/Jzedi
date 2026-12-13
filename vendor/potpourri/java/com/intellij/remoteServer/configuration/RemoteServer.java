package com.intellij.remoteServer.configuration;
import com.intellij.remoteServer.ServerType;
public interface RemoteServer<C extends ServerConfiguration> {
    String getName();
    void setName(String name);
    default java.util.UUID getUniqueId() {
        return RemoteServersManager.getInstance().getId(this);
    }
    ServerType<C> getType();
    C getConfiguration();
}
