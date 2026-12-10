package com.intellij.openapi.application;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class PathManager {
    private final Path system;

    private PathManager() {
        try {
            // The window worker's working directory is removed by its Rust owner.
            system = Files.createTempDirectory(Path.of("").toAbsolutePath(), "system-");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    public static Path getSystemDir() {
        return ApplicationManager.getApplication().getService(PathManager.class).system;
    }
    public static String getSystemPath() { return getSystemDir().toString(); }
}
