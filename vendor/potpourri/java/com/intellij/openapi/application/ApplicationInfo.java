package com.intellij.openapi.application;

import com.intellij.openapi.util.BuildNumber;

/** Host metadata supplied to a worker by its launcher. */
public final class ApplicationInfo {
    private static final ApplicationInfo INSTANCE = new ApplicationInfo();
    private final String name = System.getProperty("potpourri.host.name", "PotPourri");
    private final String product = System.getProperty("potpourri.host.product", "PP");
    private final String version = System.getProperty("potpourri.host.version", "0.1.0");
    private final String compatibilityBuild = System.getProperty("potpourri.host.compatibility-build");

    private ApplicationInfo() {}

    public static ApplicationInfo getInstance() { return INSTANCE; }
    String getHostName() { return name; }
    public String getShortVersion() { return version; }
    public String getFullVersion() { return version; }
    public String getFullApplicationName() { return name + " " + version; }
    public BuildNumber getBuild() {
        if (compatibilityBuild == null) throw new IllegalStateException("No platform compatibility revision configured");
        return new BuildNumber(product, compatibilityBuild);
    }
}
