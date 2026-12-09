package com.intellij.remoteServer.configuration;
import com.intellij.remoteServer.ServerType;
public interface RemoteServer<C extends ServerConfiguration> {
    String getName();
    ServerType<C> getType();
    C getConfiguration();
}
