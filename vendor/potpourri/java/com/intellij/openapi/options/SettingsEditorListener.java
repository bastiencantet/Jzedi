package com.intellij.openapi.options;

@FunctionalInterface
public interface SettingsEditorListener<T> {
    void stateChanged(SettingsEditor<T> editor);
}
