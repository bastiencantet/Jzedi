package com.intellij.openapi.application;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.options.ConfigurationException;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;

final class BooleanComponentSetting<T> {
    private static final String DIRECTORY_PROPERTY = "potpourri.component.settings";
    private static final String FIELD_PROPERTY = "potpourri.component.settings.fields";
    private final PersistentStateComponent<T> component;
    private final Field field;
    private final Path file;
    private boolean previous;
    private Boolean previousOnDisk;

    static <T> BooleanComponentSetting<T> open(PersistentStateComponent<T> component) {
        String directory = System.getProperty(DIRECTORY_PROPERTY);
        String fields = System.getProperty(FIELD_PROPERTY, "");
        if (directory == null || !Path.of(directory).isAbsolute()) return null;

        String service = component.getClass().getName();
        for (String entry : fields.split(",")) {
            if (!entry.startsWith(service + "#")) continue;
            try {
                String name = entry.substring(service.length() + 1);
                Field field = component.getState().getClass().getField(name);
                if (field.getType() != boolean.class || Modifier.isStatic(field.getModifiers())
                        || !field.trySetAccessible()) throw new IllegalArgumentException("Expected a boolean state field");
                Path file = Path.of(directory).resolve(service + "." + name);
                return new BooleanComponentSetting<>(component, field, file);
            } catch (IOException | ReflectiveOperationException | IllegalArgumentException failure) {
                Logger.getInstance(BooleanComponentSetting.class).error("Cannot load setting for " + service, failure);
            }
        }
        return null;
    }

    private BooleanComponentSetting(PersistentStateComponent<T> component, Field field, Path file)
            throws ReflectiveOperationException, IOException {
        this.component = component;
        this.field = field;
        this.file = file;
        T initial = component.getState();
        previous = field.getBoolean(initial);
        previousOnDisk = read();
        if (previousOnDisk != null && previousOnDisk != previous) {
            // Populate a fresh settings bean before publishing its immutable state.
            @SuppressWarnings("unchecked")
            T restored = (T) initial.getClass().getConstructor().newInstance();
            field.setBoolean(restored, previousOnDisk);
            component.loadState(restored);
            previous = previousOnDisk;
        }
    }

    void save() throws ConfigurationException {
        try {
            boolean next = field.getBoolean(component.getState());
            if (next == previous) return;
            Path directory = file.getParent();
            if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rwx------")));
            } else {
                Files.createDirectories(directory);
            }
            Path lock = file.resolveSibling(file.getFileName() + ".lock");
            try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                         LinkOption.NOFOLLOW_LINKS);
                 var lockHandle = channel.tryLock()) {
                if (lockHandle == null) throw new IOException("Another worker is saving the setting");
                Boolean stored = read();
                if (!Objects.equals(stored, previousOnDisk) && !Objects.equals(stored, next))
                    throw new IOException("The setting changed in another worker");
                Path temporary = Files.createTempFile(directory, "setting-", ".tmp");
                try {
                    Files.writeString(temporary, Boolean.toString(next), StandardCharsets.US_ASCII);
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    previous = next;
                    previousOnDisk = next;
                } finally {
                    Files.deleteIfExists(temporary);
                }
            }
        } catch (IOException | IllegalAccessException | java.nio.channels.OverlappingFileLockException failure) {
            Logger.getInstance(BooleanComponentSetting.class).error("Cannot save " + field.getName(), failure);
            throw new ConfigurationException("Could not save " + field.getName() + " in the current profile");
        }
    }

    private Boolean read() throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Component setting is not a regular file");
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            return switch (new String(input.readNBytes(6), StandardCharsets.US_ASCII)) {
                case "true" -> true;
                case "false" -> false;
                default -> throw new IOException("Invalid boolean component setting");
            };
        }
    }
}
