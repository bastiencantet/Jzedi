package com.intellij.openapi.vfs;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/** A selected save destination backed by the host rather than a process-wide write grant. */
public final class VirtualFileWrapper {
    private final VirtualFile file;
    private final BooleanSupplier active;

    public VirtualFileWrapper(VirtualFile file, BooleanSupplier active) {
        this.file = Objects.requireNonNull(file);
        this.active = Objects.requireNonNull(active);
    }

    public VirtualFile getVirtualFile(boolean createIfMissing) {
        return active.getAsBoolean() && (createIfMissing || file.exists()) ? file : null;
    }
}
