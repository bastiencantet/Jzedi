package com.intellij.util.text;

import com.intellij.openapi.util.text.Strings;
import java.util.Objects;

public final class SemVer implements Comparable<SemVer> {
    private final String raw;
    private final int major;
    private final int minor;
    private final int patch;
    private final String prerelease;
    private final String build;

    public SemVer(String raw, int major, int minor, int patch) {
        this(raw, major, minor, patch, null, null);
    }

    public SemVer(String raw, int major, int minor, int patch, String prerelease) {
        this(raw, major, minor, patch, prerelease, null);
    }

    public SemVer(String raw, int major, int minor, int patch, String prerelease, String build) {
        this.raw = Objects.requireNonNull(raw);
        this.major = major;
        this.minor = minor;
        this.patch = patch;
        this.prerelease = prerelease;
        this.build = build;
    }

    public String getRawVersion() { return raw; }
    public int getMajor() { return major; }
    public int getMinor() { return minor; }
    public int getPatch() { return patch; }
    public String getPreRelease() { return prerelease; }
    public String getBuildMeta() { return build; }

    public String getParsedVersion() {
        return major + "." + minor + "." + patch
            + (prerelease == null ? "" : "-" + prerelease) + (build == null ? "" : "+" + build);
    }

    public static SemVer parseFromText(String text) {
        if (text == null) return null;
        int first = text.indexOf('.');
        if (first < 0) return null;
        int second = text.indexOf('.', first + 1);
        if (second < 0) return null;

        int buildStart = text.indexOf('+', second + 1);
        int prereleaseStart = text.indexOf('-', second + 1);
        if (buildStart >= 0 && prereleaseStart > buildStart) prereleaseStart = -1;
        int coreEnd = prereleaseStart >= 0 ? prereleaseStart : buildStart >= 0 ? buildStart : text.length();
        try {
            int major = Integer.parseInt(text, 0, first, 10);
            int minor = Integer.parseInt(text, first + 1, second, 10);
            int patch = Integer.parseInt(text, second + 1, coreEnd, 10);
            if (major < 0 || minor < 0 || patch < 0) return null;
            String prerelease = prereleaseStart < 0 ? null
                : text.substring(prereleaseStart + 1, buildStart < 0 ? text.length() : buildStart);
            String build = buildStart < 0 ? null : text.substring(buildStart + 1);
            return new SemVer(text, major, minor, patch, prerelease, build);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    @Override public int compareTo(SemVer other) {
        int core = compareCore(other.major, other.minor, other.patch);
        if (core != 0 || Objects.equals(prerelease, other.prerelease)) return core;
        if (prerelease == null) return 1;
        if (other.prerelease == null) return -1;

        var left = prerelease.split("\\.", -1);
        var right = other.prerelease.split("\\.", -1);
        int leftCount = left.length - (prerelease.endsWith(".") ? 1 : 0);
        int rightCount = right.length - (other.prerelease.endsWith(".") ? 1 : 0);
        for (int i = 0; i < Math.min(leftCount, rightCount); i++) {
            boolean leftNumber = left[i].chars().allMatch(c -> Strings.isDecimalDigit((char) c));
            boolean rightNumber = right[i].chars().allMatch(c -> Strings.isDecimalDigit((char) c));
            if (leftNumber != rightNumber) return leftNumber ? -1 : 1;
            if (leftNumber && left[i].length() != right[i].length())
                return Integer.compare(left[i].length(), right[i].length());
            int identifier = left[i].compareTo(right[i]);
            if (identifier != 0) return identifier;
        }
        return Integer.compare(leftCount, rightCount);
    }

    private int compareCore(int major, int minor, int patch) {
        int result = Integer.compare(this.major, major);
        if (result == 0) result = Integer.compare(this.minor, minor);
        if (result == 0) result = Integer.compare(this.patch, patch);
        return result;
    }

    public boolean isGreaterOrEqualThan(int major, int minor, int patch) {
        return compareCore(major, minor, patch) >= 0;
    }

    public boolean isGreaterOrEqualThan(SemVer other) { return compareTo(other) >= 0; }
    public boolean isGreaterThan(SemVer other) { return compareTo(other) > 0; }

    @Override public boolean equals(Object other) {
        return other instanceof SemVer version && major == version.major && minor == version.minor
            && patch == version.patch && Objects.equals(prerelease, version.prerelease)
            && Objects.equals(build, version.build);
    }

    @Override public int hashCode() {
        int result = (major * 31 + minor) * 31 + patch;
        if (prerelease != null) result = result * 31 + prerelease.hashCode();
        if (build != null) result = result * 31 + build.hashCode();
        return result;
    }

    @Override public String toString() { return raw; }
}
