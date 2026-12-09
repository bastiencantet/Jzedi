package com.intellij.openapi.application;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

public final class ApplicationManager implements Application {
    private static final Map<ClassLoader, ApplicationManager> apps = new WeakHashMap<>();
    private final Map<Class<?>, Object> services = new HashMap<>();
    private final com.intellij.util.messages.MessageBus bus = com.intellij.util.messages.MessageBus.create();
    public com.intellij.util.messages.MessageBus getMessageBus() { return bus; }
    public static <T> T projectService(Class<T> type, com.intellij.openapi.project.Project project) {
        var app = (ApplicationManager)getApplication();
        synchronized (app) {
            if (app.services.containsKey(type)) return type.cast(app.services.get(type));
            try {
                var constructor = type.getDeclaredConstructor(com.intellij.openapi.project.Project.class);
                if (!constructor.canAccess(null) && !constructor.trySetAccessible()) throw new IllegalAccessException(type.getName());
                T service = constructor.newInstance(project);
                app.services.put(type, service);
                return service;
            } catch (NoSuchMethodException absent) { return app.getService(type); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        }
    }
    private Object scope;
    public static synchronized Application getApplication() {
        return apps.computeIfAbsent(Thread.currentThread().getContextClassLoader(), ignored -> new ApplicationManager());
    }

    private Object scope(ClassLoader loader) throws ReflectiveOperationException {
        if (scope == null) {
            var context = loader.loadClass("kotlin.coroutines.CoroutineContext");
            var empty = loader.loadClass("kotlin.coroutines.EmptyCoroutineContext").getField("INSTANCE").get(null);
            scope = loader.loadClass("kotlinx.coroutines.CoroutineScopeKt").getMethod("CoroutineScope", context).invoke(null, empty);
        }
        return scope;
    }

    public synchronized <T> T getService(Class<T> type) {
        if (services.containsKey(type)) return type.cast(services.get(type));
        if (type.isInterface()) return null;
        try {
            T value;
            try {
                value = type.getConstructor().newInstance();
            } catch (NoSuchMethodException absent) {
                var loader = type.getClassLoader();
                var constructor = type.getConstructor(loader.loadClass("kotlinx.coroutines.CoroutineScope"));
                value = constructor.newInstance(scope(loader));
            }
            services.put(type, value);
            return value;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create service " + type.getName(), e);
        }
    }

    public static synchronized void release(ClassLoader loader) {
        var app = apps.remove(loader);
        if (app == null) return;
        try {
            if (app.scope != null) {
                loader.loadClass("kotlinx.coroutines.CoroutineScopeKt").getMethod("cancel",
                    loader.loadClass("kotlinx.coroutines.CoroutineScope"), java.util.concurrent.CancellationException.class)
                    .invoke(null, app.scope, null);
            }
        } catch (ReflectiveOperationException | LinkageError error) { System.err.println(error); }
        for (Object value : app.services.values()) if (value instanceof com.intellij.openapi.Disposable resource) {
            try { resource.dispose(); } catch (RuntimeException error) { System.err.println(error); }
        }
        app.services.clear();
    }
}
