package com.intellij.util.messages;
import com.intellij.openapi.Disposable;
import java.lang.reflect.Proxy;
import java.util.concurrent.CopyOnWriteArrayList;
public interface MessageBus {
    MessageBusConnection connect(Disposable owner);
    default MessageBusConnection connect() { return connect((Disposable) null); }
    default SimpleMessageBusConnection connect(kotlinx.coroutines.CoroutineScope scope) {
        return ScopeConnection.bind(this, scope);
    }
    <L> L syncPublisher(Topic<L> topic);
    static MessageBus create() { return create(ignored -> java.util.List.of()); }
    static MessageBus create(java.util.function.Function<Class<?>, java.util.List<Object>> declared) {
        return new MessageBus() {
            record Subscription(Topic<?> topic, Object listener) {}
            private final CopyOnWriteArrayList<Subscription> listeners = new CopyOnWriteArrayList<>();
            public MessageBusConnection connect(Disposable owner) {
                var connection = new MessageBusConnection() {
                    private boolean closed;
                    private final java.util.List<Subscription> owned = new java.util.ArrayList<>();
                    public synchronized <L> void subscribe(Topic<L> topic, L listener) {
                        if (closed) return;
                        var subscription = new Subscription(topic, listener);
                        owned.add(subscription);
                        listeners.add(subscription);
                    }
                    public synchronized void disconnect() {
                        closed = true;
                        listeners.removeAll(owned);
                        owned.clear();
                    }
                };
                if (owner != null) com.intellij.openapi.util.Disposer.register(owner, connection::disconnect);
                return connection;
            }
            public <L> L syncPublisher(Topic<L> topic) {
                return topic.type.cast(Proxy.newProxyInstance(topic.type.getClassLoader(), new Class<?>[]{topic.type},
                    (proxy, method, args) -> {
                        for (var listener : declared.apply(topic.type)) method.invoke(listener, args);
                        for (var sub : listeners) if (sub.topic() == topic) method.invoke(sub.listener(), args);
                        return null;
                    }));
            }
        };
    }
}
