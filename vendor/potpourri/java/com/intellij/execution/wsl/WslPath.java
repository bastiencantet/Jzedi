package com.intellij.execution.wsl;

public final class WslPath {
    public static final Companion Companion = new Companion();
    private final String distribution;
    private final String path;
    private WslPath(String distribution, String path) {
        this.distribution = distribution;
        this.path = path;
    }
    public String getDistributionId() { return distribution; }
    public String getLinuxPath() { return path; }

    public static final class Companion {
        public WslPath parseWindowsUncPath(String value) {
            String normalized = value.replace((char) 92, '/');
            if (!normalized.startsWith("//")) return null;
            String[] parts = normalized.substring(2).split("/", 3);
            if (parts.length < 2 || parts[1].isBlank()) return null;
            if (!parts[0].equalsIgnoreCase("wsl$") && !parts[0].equalsIgnoreCase("wsl.localhost")) return null;
            return new WslPath(parts[1], parts.length == 3 ? "/" + parts[2] : "/");
        }
    }
}
