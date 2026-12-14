package com.intellij.util.messages;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

public interface MessageBus extends Disposable {
    boolean isDisposed();
    @Override void dispose();
    MessageBusConnection connect(Disposable owner);
    default MessageBusConnection connect() { return connect((Disposable) null); }
    default SimpleMessageBusConnection connect(kotlinx.coroutines.CoroutineScope scope) {
        return ScopeConnection.bind(this, scope);
    }
    <L> L syncPublisher(Topic<L> topic);
    static MessageBus create() { return create(ignored -> List.of()); }
    static MessageBus create(Function<Class<?>, List<Object>> declared) {
        return new LocalMessageBus(null, declared);
    }
    static MessageBus createChild(MessageBus parent, Function<Class<?>, List<Object>> declared) {
        return new LocalMessageBus((LocalMessageBus) parent, declared);
    }
}

final class LocalMessageBus implements MessageBus {
    private record Subscription(Topic<?> topic, Object listener, Connection connection) {}
    private final CopyOnWriteArrayList<Subscription> listeners = new CopyOnWriteArrayList<>();
    private final Set<Connection> connections = ConcurrentHashMap.newKeySet();
    private final CopyOnWriteArrayList<LocalMessageBus> children = new CopyOnWriteArrayList<>();
    private final LocalMessageBus parent;
    private final Function<Class<?>, List<Object>> declared;
    private volatile boolean disposed;

    LocalMessageBus(LocalMessageBus parent, Function<Class<?>, List<Object>> declared) {
        this.parent = parent;
        this.declared = declared;
        if (parent != null) {
            parent.children.add(this);
            if (parent.disposed) dispose();
        }
    }

    @Override public boolean isDisposed() { return disposed; }

    @Override public void dispose() {
        disposed = true;
        for (var connection : connections) connection.disconnect();
        listeners.clear();
        if (parent != null) parent.children.remove(this);
        for (var child : children) child.dispose();
    }

    static final class Connection implements MessageBusConnection {
        private volatile boolean closed;
        private LocalMessageBus bus;
        private final List<Subscription> owned = new ArrayList<>();
        private Runnable registration;

        Connection(LocalMessageBus bus) { this.bus = bus; }

        void releaseOnDisconnect(Runnable release) {
            synchronized (this) {
                if (!closed) {
                    registration = release;
                    return;
                }
            }
            // The parent or bus may already have retired while the callback was being installed.
            release.run();
        }

        @Override public synchronized <L> void subscribe(Topic<L> topic, L listener) {
            if (closed || bus.disposed) return;
            var subscription = new Subscription(topic, listener, this);
            owned.add(subscription);
            bus.listeners.add(subscription);
        }

        @Override public void disconnect() { dispose(); }

        @Override public void dispose() {
            Runnable release;
            synchronized (this) {
                if (closed) return;
                closed = true;
                bus.listeners.removeAll(owned);
                owned.clear();
                bus.connections.remove(this);
                bus = null;
                release = registration;
                registration = null;
            }
            if (release != null) release.run();
        }
    }

    @Override public MessageBusConnection connect(Disposable owner) {
        var connection = new Connection(this);
        connections.add(connection);
        if (disposed) {
            connection.disconnect();
            return connection;
        }
        try {
            if (owner != null) connection.releaseOnDisconnect(Disposer.registerWithDisposal(owner, connection));
        } catch (RuntimeException | LinkageError failure) {
            connection.disconnect();
            throw failure;
        }
        return connection;
    }

    @Override public <L> L syncPublisher(Topic<L> topic) {
        return topic.type.cast(Proxy.newProxyInstance(topic.type.getClassLoader(), new Class<?>[]{topic.type},
            (proxy, method, args) -> {
                publish(topic, method, args, topic.getBroadcastDirection());
                return null;
            }));
    }

    private void publish(Topic<?> topic, Method method, Object[] args, Topic.BroadcastDirection direction)
            throws ReflectiveOperationException {
        if (disposed) return;
        for (var listener : declared.apply(topic.type)) {
            if (disposed) return;
            method.invoke(listener, args);
        }
        for (var subscription : listeners) {
            if (disposed) return;
            // An earlier listener can dispose this connection while the iterator
            // still contains its subscriptions from the start of this publication.
            if (subscription.topic() == topic && !subscription.connection().closed)
                method.invoke(subscription.listener(), args);
        }
        switch (direction) {
            case TO_PARENT -> {
                if (parent != null) parent.publish(topic, method, args, direction);
            }
            case TO_CHILDREN, TO_DIRECT_CHILDREN -> {
                var childDirection = direction == Topic.BroadcastDirection.TO_CHILDREN
                    ? direction : Topic.BroadcastDirection.NONE;
                for (var child : children) child.publish(topic, method, args, childDirection);
            }
            case NONE -> {}
        }
    }
}
