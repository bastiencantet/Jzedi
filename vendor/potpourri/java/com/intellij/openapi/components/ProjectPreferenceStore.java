package com.intellij.openapi.components;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.JDOMUtil;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jdom.Element;
import org.jdom.JDOMException;

/** Bounded XML preferences for explicitly registered services in a host-provided project settings directory. */
public final class ProjectPreferenceStore {
    private static final String DIRECTORY_PROPERTY = "potpourri.project.settings";
    private static final int MAX_BYTES = 1 << 20;
    private final Path directory;
    private final String projectKey;
    private final Map<String, Preference> preferences = new LinkedHashMap<>();

    public ProjectPreferenceStore(Project project) {
        String configured = System.getProperty(DIRECTORY_PROPERTY);
        String projectPath = project.getBasePath();
        if (configured == null || projectPath == null) {
            directory = null;
            projectKey = null;
            return;
        }
        directory = Path.of(configured).normalize();
        var root = Path.of(projectPath).normalize();
        if (!directory.isAbsolute() || !root.isAbsolute()) {
            throw new IllegalArgumentException("Project preference paths must be absolute");
        }
        projectKey = digest(root.toString());
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is required for project preferences", missing);
        }
    }

    public synchronized void register(String name, PersistentStateComponent<Element> component) {
        if (directory == null) return;
        if (!name.matches("[A-Za-z][A-Za-z0-9_-]{0,63}")) {
            throw new IllegalArgumentException("Invalid preference name");
        }
        if (preferences.containsKey(name)) throw new IllegalArgumentException("Duplicate project preference " + name);
        try {
            requireDirectory();
            preferences.put(name, new Preference(name, component));
        } catch (IOException | JDOMException failure) {
            throw new IllegalStateException("Could not load project preference " + name, failure);
        }
    }

    public static void save(Project project) throws ConfigurationException {
        if (project == null || project.isDisposed()) return;
        var store = ApplicationManager.projectServiceIfCreated(ProjectPreferenceStore.class, project);
        if (store != null) store.saveChanged();
    }

    private synchronized void saveChanged() throws ConfigurationException {
        for (var entry : preferences.values()) {
            try {
                entry.save();
            } catch (IOException | IllegalArgumentException | OverlappingFileLockException failure) {
                throw new ConfigurationException("Could not save project preferences: " + failure.getMessage(),
                        failure, ConfigurationException.getDefaultTitle());
            }
        }
    }

    private void requireDirectory() throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The host must supply an existing project settings directory");
        }
    }

    private static String read(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Project preference is not a regular file");
        }
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = stream.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IOException("Project preference is too large");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        }
    }

    private static String encode(String name, Element state) {
        if (state == null) return null;
        if (!name.equals(state.getName())) throw new IllegalArgumentException("Unexpected project preference root");
        return JDOMUtil.write(state);
    }

    private final class Preference {
        private final String name;
        private final PersistentStateComponent<Element> component;
        private final Path file;
        private String expectedOnDisk;
        private String savedState;

        Preference(String name, PersistentStateComponent<Element> component) throws IOException, JDOMException {
            this.name = name;
            this.component = component;
            file = directory.resolve("project-" + projectKey + "-" + name + ".xml");
            expectedOnDisk = read(file);
            if (expectedOnDisk != null) {
                var state = JDOMUtil.load(expectedOnDisk);
                if (!name.equals(state.getName())) throw new IOException("Unexpected project preference root");
                component.loadState(state);
            }
            savedState = encode(name, component.getState());
        }

        void save() throws IOException {
            String state = encode(name, component.getState());
            if (Objects.equals(state, savedState)) return;
            String content = state == null ? JDOMUtil.write(new Element(name)) : state;
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) throw new IOException("Project preference is too large");
            requireDirectory();
            Path lock = file.resolveSibling(file.getFileName() + ".lock");
            try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                         LinkOption.NOFOLLOW_LINKS);
                 var held = channel.tryLock()) {
                if (held == null) throw new IOException("Another worker is saving this project preference");
                String current = read(file);
                if (!Objects.equals(current, expectedOnDisk) && !Objects.equals(current, content)) {
                    throw new IOException("Project preference changed in another worker");
                }
                if (!Objects.equals(current, content)) {
                    Path temporary = Files.createTempFile(directory, "project-preference-", ".tmp");
                    try {
                        Files.write(temporary, bytes, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } finally {
                        Files.deleteIfExists(temporary);
                    }
                }
                expectedOnDisk = content;
                savedState = state;
            }
        }
    }
}
