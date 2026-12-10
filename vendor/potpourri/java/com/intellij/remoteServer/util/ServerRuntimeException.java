package com.intellij.remoteServer.util;

/** Checked failure reported by a remote server operation. */
@SuppressWarnings("serial")
public class ServerRuntimeException extends Exception {
    public ServerRuntimeException(Throwable cause) {
        super(cause);
    }

    public ServerRuntimeException(String message) {
        super(message);
    }
}
