package com.intellij.platform.rpc;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.platform.rpc.backend.RemoteApiProvider;
import fleet.rpc.RemoteApi;
import fleet.rpc.RemoteApiDescriptor;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function0;

/** Resolves plugin-provided backends by descriptor identity within one window session. */
public final class RemoteApiProviderService {
    public static final Companion Companion = new Companion();
    private final Map<RemoteApiDescriptor<?>, Function0<?>> factories = new IdentityHashMap<>();
    private final Map<RemoteApiDescriptor<?>, Object> instances = new IdentityHashMap<>();
    private boolean initialized;
    private Throwable providerFailure;

    public static final class Companion {
        public Object resolve(RemoteApiDescriptor<?> descriptor, Continuation<?> continuation) {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(descriptor.getClass().getClassLoader());
                return ApplicationManager.getApplication().getService(RemoteApiProviderService.class).lookup(descriptor);
            } finally {
                thread.setContextClassLoader(previous);
            }
        }
    }

    private synchronized Object lookup(RemoteApiDescriptor<?> descriptor) {
        if (!initialized) {
            var point = ExtensionPointName.<RemoteApiProvider>create("com.intellij.platform.rpc.backend.remoteApiProvider");
            for (var provider : point.getExtensionList()) {
                try {
                    provider.remoteApis(new RemoteApiProvider.Sink() {
                        public <T extends RemoteApi<?>> void remoteApi(RemoteApiDescriptor<T> key, Function0<T> factory) {
                            factories.putIfAbsent(key, factory);
                        }
                    });
                } catch (RuntimeException | LinkageError error) {
                    providerFailure = error;
                }
            }
            initialized = true;
        }
        var factory = factories.get(descriptor);
        if (factory == null) throw new IllegalStateException("No local backend for " + descriptor.getClass().getName(), providerFailure);
        return instances.computeIfAbsent(descriptor, key -> Objects.requireNonNull(factory.invoke(), "Null RPC backend"));
    }
}
