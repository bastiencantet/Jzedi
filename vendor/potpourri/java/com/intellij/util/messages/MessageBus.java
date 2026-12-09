package com.intellij.util.messages;
import com.intellij.openapi.Disposable;
import java.lang.reflect.Proxy;
import java.util.concurrent.CopyOnWriteArrayList;
public interface MessageBus {
    MessageBusConnection connect(Disposable owner);
    <L> L syncPublisher(Topic<L> topic);
    static MessageBus create() {
        return new MessageBus() {
            record Subscription(Topic<?> topic, Object listener) {}
            private final CopyOnWriteArrayList<Subscription> listeners = new CopyOnWriteArrayList<>();
            public MessageBusConnection connect(Disposable owner) {
                return new MessageBusConnection() {
                    private final java.util.List<Subscription> owned = new java.util.ArrayList<>();
                    public synchronized <L> void subscribe(Topic<L> topic, L listener) {
                        var subscription = new Subscription(topic, listener);
                        owned.add(subscription);
                        listeners.add(subscription);
                    }
                    public synchronized void disconnect() { listeners.removeAll(owned); owned.clear(); }
                };
            }
            public <L> L syncPublisher(Topic<L> topic) {
                return topic.type.cast(Proxy.newProxyInstance(topic.type.getClassLoader(), new Class<?>[]{topic.type},
                    (proxy, method, args) -> {
                        for (var sub : listeners) if (sub.topic() == topic) method.invoke(sub.listener(), args);
                        return null;
                    }));
            }
        };
    }
}
