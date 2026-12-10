package com.intellij.ide.util;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.util.concurrent.ConcurrentHashMap;

/** Properties live for the owning application or project session. */
public final class PropertiesComponent {
    private final ConcurrentHashMap<String, String> properties = new ConcurrentHashMap<>();

    public static PropertiesComponent getInstance() {
        return ApplicationManager.getApplication().getService(PropertiesComponent.class);
    }
    public static PropertiesComponent getInstance(Project project) {
        return project.getService(PropertiesComponent.class);
    }
    public String getValue(String key) { return properties.get(key); }
    public String getValue(String key, String fallback) { return properties.getOrDefault(key, fallback); }
    public boolean isValueSet(String key) { return properties.containsKey(key); }
    public void unsetValue(String key) { properties.remove(key); }
    public void setValue(String key, String value) {
        if (value == null) unsetValue(key);
        else properties.put(key, value);
    }
    public void setValue(String key, String value, String fallback) {
        setValue(key, java.util.Objects.equals(value, fallback) ? null : value);
    }
    public boolean getBoolean(String key, boolean fallback) {
        return Boolean.parseBoolean(getValue(key, Boolean.toString(fallback)));
    }
    public boolean getBoolean(String key) { return getBoolean(key, false); }
    public boolean isTrueValue(String key) { return getBoolean(key); }
    public void setValue(String key, boolean value) { setValue(key, Boolean.toString(value)); }
    public void setValue(String key, boolean value, boolean fallback) {
        setValue(key, value == fallback ? null : Boolean.toString(value));
    }
}
