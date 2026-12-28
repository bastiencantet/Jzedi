package com.intellij.openapi.util;

public final class SystemInfo {
    private SystemInfo() {}
    private static final String OS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
    public static final boolean isMac = OS.startsWith("mac") || OS.startsWith("darwin");
    public static final boolean isWindows = OS.startsWith("windows");
    public static final boolean isLinux = OS.startsWith("linux");
    public static final boolean isUnix = !isWindows;
    public static final boolean isFileSystemCaseSensitive = (!isWindows && !isMac)
            || Boolean.getBoolean("idea.case.sensitive.fs");
}
