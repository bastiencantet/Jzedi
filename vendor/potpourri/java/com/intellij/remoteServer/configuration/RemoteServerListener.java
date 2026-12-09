package com.intellij.remoteServer.configuration;
import com.intellij.util.messages.Topic;
public interface RemoteServerListener {
    Topic<RemoteServerListener> TOPIC = Topic.create("Remote servers", RemoteServerListener.class);
    default void serverAdded(RemoteServer<?> server) {}
    default void serverRemoved(RemoteServer<?> server) {}
    default void serverChanged(RemoteServer<?> server) {}
}
