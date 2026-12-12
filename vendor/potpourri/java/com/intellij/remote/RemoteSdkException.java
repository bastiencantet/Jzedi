package com.intellij.remote;

import com.intellij.execution.ExecutionExceptionWithAttachments;
import java.net.NoRouteToHostException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;

public class RemoteSdkException extends ExecutionExceptionWithAttachments {
    private final NoRouteToHostException unreachable;

    public RemoteSdkException(String message) { this(message, null, null, null); }

    public RemoteSdkException(String message, Throwable cause) { this(message, cause, null, null); }

    public RemoteSdkException(String message, String stdout, String stderr) { this(message, null, stdout, stderr); }

    public RemoteSdkException(String message, Throwable cause, String stdout, String stderr) {
        super(message, cause, stdout, stderr);
        unreachable = findUnreachableCause(cause);
    }

    @Override public String getMessage() { return unreachable == null ? super.getMessage() : unreachable.getMessage(); }

    public static RemoteSdkException cantObtainRemoteCredentials(Throwable failure) {
        Objects.requireNonNull(failure);
        if (failure.getCause() instanceof RemoteCredentialException) {
            return new RemoteSdkException("Unable to read the remote credentials", failure);
        }
        if (failure instanceof RemoteSdkException remote) return remote;
        return new RemoteSdkException(failure.getMessage(), failure);
    }

    private static NoRouteToHostException findUnreachableCause(Throwable cause) {
        var visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (var current = cause; current != null && visited.add(current); current = current.getCause()) {
            if (current instanceof NoRouteToHostException unreachable) return unreachable;
        }
        return null;
    }
}
