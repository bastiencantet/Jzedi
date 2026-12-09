package com.intellij.openapi.components;
import com.intellij.util.messages.MessageBus;
public interface ComponentManager {
    <T> T getService(Class<T> type);
    MessageBus getMessageBus();
}
