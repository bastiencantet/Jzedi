package com.intellij.util;

public final class SystemProperties {
    private SystemProperties() {}

    public static boolean getBooleanProperty(String name, boolean defaultValue) {
        String value = System.getProperty(name);
        return value == null ? defaultValue : Boolean.parseBoolean(value);
    }

    public static String getUserHome() { return System.getProperty("user.home"); }
}
