package com.intellij.openapi.application;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.util.xmlb.annotations.Transient;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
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

final class ScalarComponentSetting<T> {
    private static final String DIRECTORY_PROPERTY = "potpourri.component.settings";
    private static final String FIELD_PROPERTY = "potpourri.component.settings.fields";
    private static final String LOCAL_PATH_PROPERTY = "potpourri.component.settings.local-paths";
    private static final int MAX_PATH_BYTES = 4096;
    private static final Set<String> LOCAL_PATHS = localPathSchema();
    private final PersistentStateComponent<T> component;
    private final Field field;
    private final Path file;
    private final boolean localPath;
    private final ProjectComponentSetting.WorkspaceSlot workspace;
    private String previous;
    private String previousOnDisk;

    private static Set<String> localPathSchema() {
        // Only a launch-time declaration can opt a field in. Runtime system properties
        // are writable by plugins and cannot approve persistence.
        if (System.getProperty(LOCAL_PATH_PROPERTY) == null) return Set.of();
        String flag = "-D" + LOCAL_PATH_PROPERTY + "=";
        return ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(argument -> argument.startsWith(flag))
                .reduce((first, last) -> last)
                .stream().flatMap(argument -> Arrays.stream(argument.substring(flag.length()).split(",")))
                .collect(Collectors.toUnmodifiableSet());
    }

    static <T> List<ScalarComponentSetting<T>> open(PersistentStateComponent<T> component) {
        String directory = System.getProperty(DIRECTORY_PROPERTY);
        if (directory == null || !Path.of(directory).isAbsolute()) return List.of();

        String service = component.getClass().getName();
        String fields = System.getProperty(FIELD_PROPERTY);
        Set<String> selected = fields == null ? null : Arrays.stream(fields.split(","))
                .filter(entry -> entry.startsWith(service + "#"))
                .map(entry -> entry.substring(service.length() + 1))
                .collect(Collectors.toSet());
        boolean persistent;
        try {
            State state = component.getClass().getAnnotation(State.class);
            if (state != null && Arrays.stream(state.storages()).anyMatch(storage -> !storage.deprecated()
                    && ProjectComponentSetting.WORKSPACE_FILE.equals(storage.value()))) return List.of();
            persistent = state != null && !state.name().isBlank() && !state.externalStorageOnly()
                    && (!state.getStateRequiresEdt() || javax.swing.SwingUtilities.isEventDispatchThread())
                    && Arrays.stream(state.storages()).anyMatch(storage -> !storage.deprecated());
            if (selected == null ? !persistent : selected.isEmpty()) return List.of();
        } catch (RuntimeException | LinkageError failure) {
            Logger.getInstance(ScalarComponentSetting.class).warn("Cannot inspect settings for " + service, failure);
            return List.of();
        }
        return open(component, Path.of(directory).resolve(service), selected, persistent, null);
    }

    static <T> List<ScalarComponentSetting<T>> openWorkspace(PersistentStateComponent<T> component,
            ProjectComponentSetting.WorkspaceSlot workspace) {
        if (!workspace.isCurrent()) return List.of();
        return open(component, workspace.file(), null, false, workspace);
    }

    private static <T> List<ScalarComponentSetting<T>> open(PersistentStateComponent<T> component,
            Path slot, Set<String> selected, boolean allowLocalPaths, ProjectComponentSetting.WorkspaceSlot workspace) {
        List<ScalarComponentSetting<T>> settings = new ArrayList<>();
        T initial;
        try {
            initial = component.getState();
            if (initial == null || initial.getClass().isAnnotationPresent(Transient.class)) return List.of();
            // The profile owns the path. Storage macros and plugin-supplied filenames never enter it.
            String memberPrefix = component.getClass().getName() + "#" + initial.getClass().getName() + "#";
            for (Field field : initial.getClass().getFields()) {
                boolean localPath = allowLocalPaths && field.getType() == String.class
                        && LOCAL_PATHS.contains(memberPrefix + field.getName());
                int modifiers = field.getModifiers();
                if ((!localPath && field.getType() != boolean.class) || Modifier.isStatic(modifiers)
                        || Modifier.isTransient(modifiers) || field.isSynthetic()
                        || selected != null && !selected.contains(field.getName())
                        || field.isAnnotationPresent(Transient.class) || !field.trySetAccessible()) continue;
                Path file = slot.resolveSibling(slot.getFileName() + "." + field.getName());
                try {
                    settings.add(new ScalarComponentSetting<>(component, initial, field, file, localPath, workspace));
                } catch (IOException | IllegalAccessException failure) {
                    Logger.getInstance(ScalarComponentSetting.class).warn("Cannot read " + field.getName(), failure);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            Logger.getInstance(ScalarComponentSetting.class).warn("Cannot inspect settings for " + component.getClass().getName(), failure);
            return List.of();
        }
        if (settings.stream().noneMatch(setting -> setting.previousOnDisk != null
                && !Objects.equals(setting.previousOnDisk, setting.previous))) return settings;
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
                if (setting.previousOnDisk != null) {
                    setting.field.set(restored, setting.decode(setting.previousOnDisk));
                }
            }
            if (workspace != null && !workspace.isCurrent()) return List.of();
            component.loadState(restored);
            for (var setting : settings) {
                if (setting.previousOnDisk != null) setting.previous = setting.previousOnDisk;
            }
        } catch (ReflectiveOperationException | IOException | IllegalArgumentException failure) {
            Logger.getInstance(ScalarComponentSetting.class).error("Cannot restore settings for " + component.getClass().getName(), failure);
            return List.of();
        }
        return settings;
    }

    private ScalarComponentSetting(PersistentStateComponent<T> component, T initial, Field field, Path file,
            boolean localPath, ProjectComponentSetting.WorkspaceSlot workspace)
            throws IllegalAccessException, IOException {
        this.component = component;
        this.field = field;
        this.file = file;
        this.localPath = localPath;
        this.workspace = workspace;
        previous = encode(initial);
        if (workspace != null && !workspace.isCurrent()) {
            throw new IOException("Workspace slot changed before reading a preference");
        }
        previousOnDisk = read();
    }

    void save() throws ConfigurationException {
        if (workspace != null && !workspace.isCurrent()) return;
        try {
            String next = encode(component.getState());
            if (next.equals(previous)) return;
            Path directory = file.getParent();
            if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rwx------")));
            } else {
                Files.createDirectories(directory);
            }
            if (workspace != null && !workspace.isCurrent()) return;
            Path lock = file.resolveSibling(file.getFileName() + ".lock");
            try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                         LinkOption.NOFOLLOW_LINKS);
                 var lockHandle = channel.tryLock()) {
                if (lockHandle == null) throw new IOException("Another worker is saving the setting");
                if (workspace != null && !workspace.isCurrent()) return;
                String stored = read();
                if (!Objects.equals(stored, previousOnDisk) && !Objects.equals(stored, next))
                    throw new IOException("The setting changed in another worker");
                Path temporary = Files.createTempFile(directory, "setting-", ".tmp");
                try {
                    Files.writeString(temporary, next, StandardCharsets.UTF_8);
                    if (workspace != null && !workspace.isCurrent()) return;
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    previous = next;
                    previousOnDisk = next;
                } finally {
                    Files.deleteIfExists(temporary);
                }
            }
        } catch (IOException | IllegalAccessException | java.nio.channels.OverlappingFileLockException failure) {
            Logger.getInstance(ScalarComponentSetting.class).error("Cannot save " + field.getName(), failure);
            throw new ConfigurationException("Could not save " + field.getName() + " in the current profile");
        }
    }

    private String encode(T state) throws IllegalAccessException, IOException {
        if (!localPath) return Boolean.toString(field.getBoolean(state));
        String value = (String) field.get(state);
        if (value == null) return "-";
        checkLocalPath(value);
        return "+" + value;
    }

    private Object decode(String stored) throws IOException {
        if (!localPath) {
            return switch (stored) {
                case "true" -> true;
                case "false" -> false;
                default -> throw new IOException("Invalid boolean component setting");
            };
        }
        if (stored.equals("-")) return null;
        if (!stored.startsWith("+")) throw new IOException("Invalid local path setting");
        String value = stored.substring(1);
        checkLocalPath(value);
        return value;
    }

    static void checkLocalPath(String value) throws IOException {
        if (value.isEmpty()) return;
        try {
            // Validate syntax only. A setting must never resolve or open the referenced path.
            if (value.length() > MAX_PATH_BYTES || value.startsWith("//") || value.startsWith("\\") || !Path.of(value).isAbsolute()
                    || value.getBytes(StandardCharsets.UTF_8).length > MAX_PATH_BYTES
                    || value.codePoints().anyMatch(Character::isISOControl)
                    || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
                throw new IOException("Invalid local path setting");
            }
        } catch (InvalidPathException failure) {
            throw new IOException("Invalid local path setting");
        }
    }

    private String read() throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Component setting is not a regular file");
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            int limit = localPath ? MAX_PATH_BYTES + 1 : 5;
            byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("Component setting exceeds limit");
            String stored = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            decode(stored);
            return stored;
        }
    }
}
