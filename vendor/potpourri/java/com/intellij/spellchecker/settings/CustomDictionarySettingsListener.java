package com.intellij.spellchecker.settings;

import com.intellij.util.messages.Topic;
import java.util.List;

public interface CustomDictionarySettingsListener {
    Companion Companion = new Companion();
    Topic<CustomDictionarySettingsListener> CUSTOM_DICTIONARY_SETTINGS_TOPIC =
            new Topic<>(CustomDictionarySettingsListener.class, Topic.BroadcastDirection.NONE);

    void customDictionaryPathsChanged(List<String> paths);

    final class Companion {
        private Companion() {}
    }
}
