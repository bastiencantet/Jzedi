package com.intellij.util;

public final class SystemProperties {
    private SystemProperties() {}

    public static String getUserHome() { return System.getProperty("user.home"); }
}
