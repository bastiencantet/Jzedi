package com.intellij.execution.services;
import com.intellij.util.messages.Topic;

public interface ServiceEventListener {
    Topic<ServiceEventListener> TOPIC = new Topic<>(ServiceEventListener.class);
    void handle(ServiceEvent event);

    enum EventType {
        RESET, SERVICE_ADDED, SERVICE_REMOVED, SERVICE_CHANGED,
        SERVICE_STRUCTURE_CHANGED, SERVICE_CHILDREN_CHANGED
    }

    final class ServiceEvent {
        public final EventType type;
        public final Object target;
        public final Class<?> contributorClass;
        public final Object parent;

        private ServiceEvent(EventType type, Object target, Class<?> contributorClass, Object parent) {
            this.type = type;
            this.target = target;
            this.contributorClass = contributorClass;
            this.parent = parent;
        }

        public ServiceEvent(Class<?> contributorClass) {
            this(EventType.RESET, contributorClass, contributorClass, null);
        }

        public Class<?> contributorClass() { return contributorClass; }

        public static ServiceEvent createResetEvent(Class<?> contributorClass) {
            return new ServiceEvent(contributorClass);
        }

        public static ServiceEvent createEvent(EventType type, Object target, Class<?> contributorClass) {
            return new ServiceEvent(type, target, contributorClass, null);
        }

        public static ServiceEvent createServiceAddedEvent(Object target, Class<?> contributorClass, Object parent) {
            return new ServiceEvent(EventType.SERVICE_ADDED, target, contributorClass, parent);
        }
    }
}
