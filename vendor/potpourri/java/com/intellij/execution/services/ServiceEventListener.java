package com.intellij.execution.services;
import com.intellij.util.messages.Topic;

public interface ServiceEventListener {
    Topic<ServiceEventListener> TOPIC = new Topic<>(ServiceEventListener.class);
    void handle(ServiceEvent event);

    record ServiceEvent(Class<?> contributorClass) {
        public static ServiceEvent createResetEvent(Class<?> contributorClass) {
            return new ServiceEvent(contributorClass);
        }
    }
}
