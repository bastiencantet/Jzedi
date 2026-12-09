package com.intellij.remoteServer.runtime;

public abstract class ServerConnector<T> {
    public interface ConnectionCallback<T> {
        void connected(T runtime);
        void errorOccurred(String message);
    }
    public abstract void connect(ConnectionCallback<T> callback);
}
