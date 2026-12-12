package com.intellij.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.Disposer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EventListener;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

public final class EventDispatcher<T extends EventListener> {
    private static final Logger LOG = Logger.getInstance(EventDispatcher.class);
    private static final class Registration<L> {
        final L listener;
        Registration(L listener) { this.listener = Objects.requireNonNull(listener); }
    }

    private final List<Registration<T>> listeners = new CopyOnWriteArrayList<>();
    private final T multicaster;

    private EventDispatcher(Class<T> type, Map<String, Object> defaults) {
        multicaster = proxy(type, this::getListeners, defaults);
    }

    public static <T extends EventListener> EventDispatcher<T> create(Class<T> type) {
        return create(type, Map.of());
    }

    public static <T extends EventListener> EventDispatcher<T> create(Class<T> type, Map<String, Object> defaults) {
        return new EventDispatcher<>(type, Collections.unmodifiableMap(new HashMap<>(defaults)));
    }

    public static <T> T createMulticaster(Class<T> type, Supplier<? extends Iterable<T>> listeners) {
        return proxy(type, listeners, Map.of());
    }

    private static <T> T proxy(Class<T> type, Supplier<? extends Iterable<T>> listeners, Map<String, Object> defaults) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            String name = method.getName();
            if (method.getDeclaringClass() == Object.class) {
                return switch (name) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "Event multicaster for " + type.getName();
                    default -> throw new AssertionError(method);
                };
            }
            if (defaults.containsKey(name)) return defaults.get(name);
            if (method.getReturnType() != void.class)
                throw new IllegalStateException("Missing multicast return value for " + method);
            var failures = new ArrayList<Throwable>();
            for (T listener : listeners.get()) {
                try {
                    if (!method.canAccess(listener) && !method.trySetAccessible())
                        throw new IllegalAccessException(method.toString());
                    method.invoke(listener, args);
                } catch (InvocationTargetException wrapped) {
                    if (!(wrapped.getCause() instanceof AbstractMethodError)) failures.add(wrapped.getCause());
                } catch (IllegalAccessException failure) {
                    failures.add(failure);
                }
            }
            if (Boolean.getBoolean("ijpl.event.dispatcher.rethrows.errors.from.listeners") && !failures.isEmpty()) {
                var first = failures.remove(0);
                for (Throwable failure : failures)
                    if (failure != first) first.addSuppressed(failure);
                throw first;
            }
            failures.forEach(LOG::warn);
            return null;
        }));
    }

    public T getMulticaster() { return multicaster; }

    public void addListener(T listener) { listeners.add(new Registration<>(listener)); }

    public void addListener(T listener, Disposable parent) {
        Objects.requireNonNull(parent, "parent");
        var registration = new Registration<>(listener);
        listeners.add(registration);
        try {
            Disposer.register(parent, () -> listeners.remove(registration));
        } catch (RuntimeException failure) {
            listeners.remove(registration);
            throw failure;
        }
    }

    public void removeListener(T listener) {
        Objects.requireNonNull(listener, "listener");
        for (var registration : listeners) {
            if (registration.listener == listener && listeners.remove(registration)) return;
        }
    }

    public boolean hasListeners() { return !listeners.isEmpty(); }
    public List<T> getListeners() { return listeners.stream().map(registration -> registration.listener).toList(); }
}
