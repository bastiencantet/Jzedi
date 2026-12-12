package com.intellij.openapi.application;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class PathManager {
    private final Path system;
    private final Path plugins;
    private final Path options;

    private PathManager() {
        try {
            // The window worker's working directory is removed by its Rust owner.
            system = Files.createTempDirectory(Path.of("").toAbsolutePath(), "system-");
            plugins = Files.createDirectory(system.resolve("plugins"));
            options = Files.createDirectories(system.resolve("config").resolve("options"));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    public static Path getSystemDir() {
        return ApplicationManager.getApplication().getService(PathManager.class).system;
    }
    public static String getPluginsPath() {
        return ApplicationManager.getApplication().getService(PathManager.class).plugins.toString();
    }

    public static Path getOptionsDir() {
        return ApplicationManager.getApplication().getService(PathManager.class).options;
    }

    public static String getOptionsPath() { return getOptionsDir().toString(); }
    public static Path getConfigDir() { return getOptionsDir().getParent(); }
    public static String getConfigPath() { return getConfigDir().toString(); }
    public static String getSystemPath() { return getSystemDir().toString(); }
}
