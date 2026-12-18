package com.intellij.codeWithMe;

import com.intellij.openapi.application.AccessToken;
import java.util.ArrayDeque;
import java.util.Objects;
import kotlin.Unit;
import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.CopyableThreadContextElement;

/** A coroutine can suspend on one thread and resume on another before the old thread unwinds. */
public final class ClientIdContextElement extends AbstractCoroutineContextElement
        implements CopyableThreadContextElement<Unit> {
    public static final class Key implements CoroutineContext.Key {
        private Key() {}
    }
    public static final Key Key = new Key();
    private final ClientId clientId;
    private final ThreadLocal<ArrayDeque<AccessToken>> active = new ThreadLocal<>();

    public ClientIdContextElement(ClientId id) {
        super(Key);
        clientId = id;
    }
    public ClientId getClientId() { return clientId; }

    @Override public Unit updateThreadContext(CoroutineContext context) {
        var tokens = active.get();
        if (tokens == null) {
            tokens = new ArrayDeque<>();
            active.set(tokens);
        }
        tokens.push(ClientId.withExplicitClientId(clientId));
        return Unit.INSTANCE;
    }
    @Override public void restoreThreadContext(CoroutineContext context, Unit old) {
        var tokens = active.get();
        if (tokens == null || tokens.isEmpty()) throw new IllegalStateException("Unbalanced client context");
        try { tokens.pop().finish(); }
        finally { if (tokens.isEmpty()) active.remove(); }
    }
    @Override public CopyableThreadContextElement<Unit> copyForChild() {
        return new ClientIdContextElement(clientId);
    }
    @Override public CoroutineContext mergeForChild(CoroutineContext.Element replacement) {
        return Objects.requireNonNull(replacement);
    }

    @Override public boolean equals(Object other) {
        return other instanceof ClientIdContextElement element && Objects.equals(clientId, element.clientId);
    }
    @Override public int hashCode() { return Objects.hashCode(clientId); }
    @Override public String toString() { return "ClientId=" + clientId; }
}
