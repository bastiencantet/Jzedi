package com.intellij.codeWithMe;

import kotlin.coroutines.CoroutineContext;

public final class ClientIdKt {
    private ClientIdKt() {}
    public static boolean isForeignClientOnServer() { return !ClientId.isCurrentlyUnderLocalId() && !isOnGuest(); }
    public static boolean isOnGuest() { return !ClientId.getLocalId().equals(ClientId.Companion.getDefaultLocalId()); }
    public static ClientId getCurrentThreadClientId() { return ClientId.getCurrentOrNull(); }
    public static CoroutineContext.Element asContextElement(ClientId client) { return new ClientIdContextElement(client); }
    public static ClientIdContextElement getClientIdContextElement(CoroutineContext context) {
        return (ClientIdContextElement) context.get(ClientIdContextElement.Key);
    }
    public static ClientId clientId(CoroutineContext context) {
        var element = getClientIdContextElement(context);
        return element == null ? null : element.getClientId();
    }
}
