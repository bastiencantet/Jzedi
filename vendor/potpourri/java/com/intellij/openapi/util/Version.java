package com.intellij.openapi.util;

import java.io.Serializable;
import java.util.Objects;
import java.util.regex.Pattern;

public class Version implements Comparable<Version>, Serializable {
    private static final long serialVersionUID = 1L;
    private static final Pattern CORE = Pattern.compile("^\\s*(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?");
    public final int major;
    public final int minor;
    public final int bugfix;

    public Version(int major, int minor) { this(major, minor, 0); }

    public Version(int major, int minor, int bugfix) {
        this.major = major;
        this.minor = minor;
        this.bugfix = bugfix;
    }

    public static Version parseVersion(String text) {
        if (text == null) return null;
        var match = CORE.matcher(text);
        if (!match.find()) return null;
        try {
            return new Version(Integer.parseInt(match.group(1)),
                               match.group(2) == null ? 0 : Integer.parseInt(match.group(2)),
                               match.group(3) == null ? 0 : Integer.parseInt(match.group(3)));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    @Override public int compareTo(Version other) {
        int ordering = Integer.compare(major, other.major);
        if (ordering == 0) ordering = Integer.compare(minor, other.minor);
        return ordering == 0 ? Integer.compare(bugfix, other.bugfix) : ordering;
    }

    @Override public boolean equals(Object other) {
        return other instanceof Version version && compareTo(version) == 0;
    }

    @Override public int hashCode() { return Objects.hash(major, minor, bugfix); }
    @Override public String toString() { return major + "." + minor + "." + bugfix; }
}
