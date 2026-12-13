package com.intellij.platform.rpc;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.platform.rpc.backend.RemoteApiProvider;
import fleet.rpc.RemoteApi;
import fleet.rpc.RemoteApiDescriptor;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function0;
import potpourri.WindowPool;

/** Resolves active backend declarations within the calling window. */
public final class RemoteApiProviderService implements Disposable {
    public static final Companion Companion = new Companion();

    private static final class Registry {
        private final Map<RemoteApiDescriptor<?>, Function0<? extends RemoteApi<?>>> factories = new IdentityHashMap<>();
        private final Map<RemoteApiDescriptor<?>, RemoteApi<?>> instances = new IdentityHashMap<>();
        private boolean initialized;
        private Throwable providerFailure;
    }

    private volatile Registry registry = new Registry();

    public static final class Companion {
        public Object resolve(RemoteApiDescriptor<?> descriptor, Continuation<?> continuation) {
            var owner = WindowPool.callerWindowOwner();
            var descriptorLoader = descriptor.getClass().getClassLoader();
            var descriptorOwner = WindowPool.windowOwnerOf(descriptorLoader);
            if (descriptorOwner != null && descriptorOwner != owner)
                throw new IllegalStateException("RPC descriptor belongs to another window");
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                // A shared descriptor may be defined by the host. Its defining loader
                // provides the ABI, while the caller owns the extension point and instance.
                thread.setContextClassLoader(owner == null ? descriptorLoader : owner);
                var project = WindowPool.windowProjectOf(owner);
                if (owner != null && project == null) throw new ProcessCanceledException();
                var service = ApplicationManager.getApplication().getService(RemoteApiProviderService.class);
                var backend = service.lookup(descriptor);
                if (owner != null && WindowPool.windowProjectOf(owner) != project)
                    throw new ProcessCanceledException();
                return backend;
            } finally {
                thread.setContextClassLoader(previous);
            }
        }
    }

    private RemoteApi<?> lookup(RemoteApiDescriptor<?> descriptor) {
        var current = registry;
        if (current == null) throw new ProcessCanceledException();
        synchronized (current) {
            requireActive(current);
            if (!current.initialized) {
                var point = ExtensionPointName.<RemoteApiProvider>create("com.intellij.platform.rpc.backend.remoteApiProvider");
                for (var provider : point.getExtensionList()) {
                    requireActive(current);
                    try {
                        provider.remoteApis(new RemoteApiProvider.Sink() {
                            public <T extends RemoteApi<?>> void remoteApi(RemoteApiDescriptor<T> key, Function0<T> factory) {
                                current.factories.putIfAbsent(key, factory);
                            }
                        });
                    } catch (RuntimeException | LinkageError error) {
                        current.providerFailure = error;
                    }
                }
                current.initialized = true;
            }
            requireActive(current);
            var factory = current.factories.get(descriptor);
            if (factory == null)
                throw new IllegalStateException("No local backend for " + descriptor.getClass().getName(), current.providerFailure);
            var backend = current.instances.computeIfAbsent(descriptor,
                    key -> Objects.requireNonNull(factory.invoke(), "Null RPC backend"));
            requireActive(current);
            return backend;
        }
    }

    private void requireActive(Registry current) {
        if (registry != current) throw new ProcessCanceledException();
    }

    @Override public void dispose() {
        // Release the registry without waiting for plugin code in an in-flight factory.
        registry = null;
    }
}
