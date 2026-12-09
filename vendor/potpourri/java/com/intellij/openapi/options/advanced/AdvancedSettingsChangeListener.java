package com.intellij.openapi.options.advanced;
import com.intellij.util.messages.Topic;

public interface AdvancedSettingsChangeListener {
    Topic<AdvancedSettingsChangeListener> TOPIC = new Topic<>(AdvancedSettingsChangeListener.class);
    void advancedSettingChanged(String id, Object oldValue, Object newValue);
}
