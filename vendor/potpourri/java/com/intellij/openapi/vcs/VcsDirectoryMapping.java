package com.intellij.openapi.vcs;

import java.util.Objects;
import java.util.function.Supplier;

public final class VcsDirectoryMapping {
    public static final String DEFAULT_MAPPING_DIR = "";
    public static final Supplier<String> PROJECT_CONSTANT = () -> "<Project>";
    public static final VcsDirectoryMapping[] EMPTY_ARRAY = new VcsDirectoryMapping[0];

    private final String directory;
    private final String vcs;

    public VcsDirectoryMapping(String directory, String vcs) {
        this.directory = Objects.requireNonNull(directory).replace('\\', '/');
        this.vcs = vcs == null ? "" : vcs;
    }

    public static VcsDirectoryMapping createDefault(String vcs) {
        return new VcsDirectoryMapping(DEFAULT_MAPPING_DIR, vcs);
    }

    public String getDirectory() { return directory; }
    public String getVcs() { return vcs; }
    public boolean isDefaultMapping() { return directory.isEmpty(); }
    public boolean isNoneMapping() { return vcs.isEmpty(); }

    @Override public boolean equals(Object other) {
        return other instanceof VcsDirectoryMapping mapping
            && directory.equals(mapping.directory) && vcs.equals(mapping.vcs);
    }

    @Override public int hashCode() { return Objects.hash(directory, vcs); }
    @Override public String toString() { return isDefaultMapping() ? PROJECT_CONSTANT.get() : directory; }
}
