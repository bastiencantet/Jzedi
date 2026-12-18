package com.intellij.ide.ui;

import com.intellij.util.messages.Topic;
import java.util.EventListener;

@FunctionalInterface
public interface UISettingsListener extends EventListener {
    Topic<UISettingsListener> TOPIC = Topic.create("UI settings changed", UISettingsListener.class);
    void uiSettingsChanged(UISettings settings);
}
