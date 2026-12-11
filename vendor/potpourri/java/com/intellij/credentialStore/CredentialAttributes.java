package com.intellij.credentialStore;

import kotlin.jvm.internal.DefaultConstructorMarker;

public record CredentialAttributes(String serviceName, String userName, Class<?> requestor,
                                   boolean isPasswordMemoryOnly) {
    public CredentialAttributes(String serviceName, String userName, Class<?> requestor,
                                boolean isPasswordMemoryOnly, int mask, DefaultConstructorMarker marker) {
        this(serviceName, (mask & 2) != 0 ? null : userName, (mask & 4) != 0 ? null : requestor,
                (mask & 8) == 0 && isPasswordMemoryOnly);
    }
}
