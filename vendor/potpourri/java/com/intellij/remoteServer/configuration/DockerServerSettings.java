package com.intellij.remoteServer.configuration;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.remoteServer.ServerType;
import java.io.IOException;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.jdom.Element;
import org.jdom.JDOMException;

/** Stores the known Docker connection fields without retaining a live connection or plugin credentials. */
final class DockerServerSettings {
    private static final String TYPE = "com.intellij.docker.DockerCloudType";
    private static final String CONFIGURATION = "com.intellij.docker.DockerCloudConfiguration";
    private static final int LIMIT = 256 * 1024;
    private static final List<String> FIELDS = List.of(
            "ApiUrl", "CertificatesPath", "CustomConfiguratorId", "Machine",
            "DockerExePath", "DockerComposeExePath");
    private final Path file;
    private String previous;

    static boolean supports(ServerType<?> type) { return type.getClass().getName().equals(TYPE); }

    static DockerServerSettings open() {
        String directory = System.getProperty("potpourri.server.settings");
        return directory == null ? null : new DockerServerSettings(Path.of(directory).resolve("docker.xml"));
    }

    private DockerServerSettings(Path file) { this.file = file; }

    List<Element> load() throws IOException, JDOMException {
        previous = read();
        if (previous == null) return List.of();
        Element root = JDOMUtil.load(previous);
        if (!root.getName().equals("docker-servers") || !"1".equals(root.getAttributeValue("version")))
            throw new IOException("Unknown Docker settings format");
        return root.getChildren("server");
    }

    void restore(ServerConfiguration config, Element entry) throws ReflectiveOperationException {
        requireConfiguration(config);
        for (String field : FIELDS) {
            String value = entry.getAttributeValue(field);
            if (value != null && (!field.equals("ApiUrl") || safeEndpoint(value)))
                config.getClass().getMethod("set" + field, String.class).invoke(config, value);
        }
        String detect = entry.getAttributeValue("AutoDetectExePaths");
        if (detect != null)
            config.getClass().getMethod("setAutoDetectExePaths", Boolean.class)
                    .invoke(config, Boolean.valueOf(detect));
    }

    void save(List<RemoteServer<?>> servers) throws IOException, ReflectiveOperationException {
        var root = new Element("docker-servers").setAttribute("version", "1");
        for (var server : servers) {
            var config = server.getConfiguration();
            requireConfiguration(config);
            var entry = new Element("server").setAttribute("name", server.getName())
                    .setAttribute("id", server.getUniqueId().toString());
            for (String field : FIELDS) {
                String value = (String) config.getClass().getMethod("get" + field).invoke(config);
                if (value != null && (!field.equals("ApiUrl") || safeEndpoint(value)))
                    entry.setAttribute(field, value);
            }
            var detect = config.getClass().getMethod("getAutoDetectExePaths").invoke(config);
            if (detect != null) entry.setAttribute("AutoDetectExePaths", detect.toString());
            root.addContent(entry);
        }
        String next = JDOMUtil.write(root);
        if (next.equals(previous)) return;
        byte[] bytes = next.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LIMIT) throw new IOException("Docker settings exceed the file limit");
        Path directory = file.getParent();
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(directory);
        }
        Path lockFile = file.resolveSibling("docker.lock");
        try (var channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                     LinkOption.NOFOLLOW_LINKS);
             var ignored = channel.lock()) {
            if (!java.util.Objects.equals(previous, read()))
                throw new IOException("Docker settings changed in another window. Reopen this tool window.");
            Path temp = Files.createTempFile(file.getParent(), "docker-", ".tmp");
            try {
                Files.write(temp, bytes);
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                previous = next;
            } finally { Files.deleteIfExists(temp); }
        }
    }

    private String read() throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Docker settings are not a regular file");
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = input.readNBytes(LIMIT + 1);
            if (data.length > LIMIT) throw new IOException("Docker settings exceed the file limit");
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private static void requireConfiguration(ServerConfiguration config) {
        if (!config.getClass().getName().equals(CONFIGURATION))
            throw new IllegalArgumentException("Unexpected Docker configuration type");
    }

    private static boolean safeEndpoint(String value) {
        try {
            URI uri = URI.create(value);
            String user = uri.getUserInfo();
            if (value.isEmpty()) return true;
            String scheme = uri.getScheme();
            return !uri.isOpaque() && scheme != null
                    && List.of("unix", "tcp", "http", "https", "ssh", "npipe").contains(scheme.toLowerCase(java.util.Locale.ROOT))
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && (uri.getRawAuthority() == null || uri.getHost() != null)
                    && (user == null || (scheme.equalsIgnoreCase("ssh") && !user.contains(":")));
        } catch (IllegalArgumentException error) { return false; }
    }
}
