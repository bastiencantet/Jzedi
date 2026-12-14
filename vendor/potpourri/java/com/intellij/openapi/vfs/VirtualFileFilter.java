package com.intellij.openapi.vfs;

/** A virtual-file predicate. Approval and file access remain with the caller. */
@FunctionalInterface
public interface VirtualFileFilter {
    VirtualFileFilter ALL = constant(true);
    VirtualFileFilter NONE = constant(false);

    boolean accept(VirtualFile file);

    default VirtualFileFilter and(VirtualFileFilter other) {
        if (other == null) throw new IllegalArgumentException("Expected another virtual file filter");
        return file -> accept(file) && other.accept(file);
    }

    private static VirtualFileFilter constant(boolean accepted) {
        return new VirtualFileFilter() {
            @Override public boolean accept(VirtualFile file) {
                if (file == null) throw new IllegalArgumentException("Expected a virtual file");
                return accepted;
            }

            @Override public String toString() { return accepted ? "ALL" : "NONE"; }
        };
    }
}
