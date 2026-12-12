package com.intellij.platform.eel.provider;

import com.intellij.platform.eel.EelDescriptor;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Objects;

/** Classifies the file-system namespace without resolving the path or authorizing access. */
public final class EelPathDescriptorKt {
    private EelPathDescriptorKt() {}

    public static EelDescriptor getEelDescriptor(Path path) {
        if (Objects.requireNonNull(path, "path").getFileSystem() != FileSystems.getDefault()) {
            throw new UnsupportedOperationException("Eel routing for non-default file systems is unavailable");
        }
        return LocalEelDescriptor.INSTANCE;
    }
}
