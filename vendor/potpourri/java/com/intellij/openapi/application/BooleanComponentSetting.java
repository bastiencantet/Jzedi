package com.intellij.openapi.application;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.util.xmlb.annotations.Transient;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

final class BooleanComponentSetting<T> {
    private static final String DIRECTORY_PROPERTY = "potpourri.component.settings";
    private static final String FIELD_PROPERTY = "potpourri.component.settings.fields";
    private final PersistentStateComponent<T> component;
    private final Field field;
    private final Path file;
    private boolean previous;
    private Boolean previousOnDisk;

    static <T> List<BooleanComponentSetting<T>> open(PersistentStateComponent<T> component) {
        String directory = System.getProperty(DIRECTORY_PROPERTY);
        if (directory == null || !Path.of(directory).isAbsolute()) return List.of();

        String service = component.getClass().getName();
        String fields = System.getProperty(FIELD_PROPERTY);
        Set<String> selected = fields == null ? null : Arrays.stream(fields.split(","))
                .filter(entry -> entry.startsWith(service + "#"))
                .map(entry -> entry.substring(service.length() + 1))
                .collect(Collectors.toSet());
        try {
            State state = component.getClass().getAnnotation(State.class);
            if (state != null && Arrays.stream(state.storages()).anyMatch(storage -> !storage.deprecated()
                    && ProjectComponentSetting.WORKSPACE_FILE.equals(storage.value()))) return List.of();
            if (selected == null) {
                if (state == null || state.name().isBlank() || state.externalStorageOnly()
                        || state.getStateRequiresEdt() && !javax.swing.SwingUtilities.isEventDispatchThread()
                        || Arrays.stream(state.storages()).noneMatch(storage -> !storage.deprecated())) return List.of();
            } else if (selected.isEmpty()) {
                return List.of();
            }
        } catch (RuntimeException | LinkageError failure) {
            Logger.getInstance(BooleanComponentSetting.class).warn("Cannot inspect settings for " + service, failure);
            return List.of();
        }
        return open(component, Path.of(directory).resolve(service), selected);
    }

    static <T> List<BooleanComponentSetting<T>> openWorkspace(PersistentStateComponent<T> component, Path slot) {
        return open(component, slot, null);
    }

    private static <T> List<BooleanComponentSetting<T>> open(PersistentStateComponent<T> component,
            Path slot, Set<String> selected) {
        List<BooleanComponentSetting<T>> settings = new ArrayList<>();
        T initial;
        try {
            initial = component.getState();
            if (initial == null || initial.getClass().isAnnotationPresent(Transient.class)) return List.of();
            // The profile owns the path. Storage macros and plugin-supplied filenames never enter it.
            for (Field field : initial.getClass().getFields()) {
                int modifiers = field.getModifiers();
                if (field.getType() != boolean.class || Modifier.isStatic(modifiers)
                        || Modifier.isTransient(modifiers) || field.isSynthetic()
                        || selected != null && !selected.contains(field.getName())
                        || field.isAnnotationPresent(Transient.class) || !field.trySetAccessible()) continue;
                Path file = slot.resolveSibling(slot.getFileName() + "." + field.getName());
                try {
                    settings.add(new BooleanComponentSetting<>(component, initial, field, file));
                } catch (IOException | IllegalAccessException failure) {
                    Logger.getInstance(BooleanComponentSetting.class).warn("Cannot read " + field.getName(), failure);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            Logger.getInstance(BooleanComponentSetting.class).warn("Cannot inspect settings for " + component.getClass().getName(), failure);
            return List.of();
        }
        if (settings.stream().noneMatch(setting -> setting.previousOnDisk != null
                && setting.previousOnDisk != setting.previous)) return settings;
        try {
            // Publish one complete bean so restoring another field preserves earlier selections.
            @SuppressWarnings("unchecked")
            T restored = (T) initial.getClass().getConstructor().newInstance();
            for (Field field : initial.getClass().getFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && field.trySetAccessible()) {
                    field.set(restored, field.get(initial));
                }
            }
            for (var setting : settings) {
                setting.field.setBoolean(restored,
                        setting.previousOnDisk == null ? setting.previous : setting.previousOnDisk);
            }
            component.loadState(restored);
            for (var setting : settings) {
                if (setting.previousOnDisk != null) setting.previous = setting.previousOnDisk;
            }
        } catch (ReflectiveOperationException | IllegalArgumentException failure) {
            Logger.getInstance(BooleanComponentSetting.class).error("Cannot restore settings for " + component.getClass().getName(), failure);
            return List.of();
        }
        return settings;
    }

    private BooleanComponentSetting(PersistentStateComponent<T> component, T initial, Field field, Path file)
            throws IllegalAccessException, IOException {
        this.component = component;
        this.field = field;
        this.file = file;
        previous = field.getBoolean(initial);
        previousOnDisk = read();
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
