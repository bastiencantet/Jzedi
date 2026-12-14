package com.intellij.ide.plugins;

import com.intellij.openapi.extensions.PluginId;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/** A worker reports mounted descriptors and the activation state supplied by its host. */
public final class PluginManagerCore {
    private PluginManagerCore() {}

    // Values must not retain classes or objects from the window loader.
    private static final Map<ClassLoader, Scope> workers = new WeakHashMap<>();
    private static final class Scope {
        private final Set<String> disabled;
        private Map<PluginId, IdeaPluginDescriptor> loaded;

        private Scope(Set<String> disabled) { this.disabled = disabled; }

        private synchronized Map<PluginId, IdeaPluginDescriptor> descriptors(ClassLoader loader) {
            if (loaded == null) loaded = read(loader, disabled);
            return loaded;
        }
    }

    private record Metadata(PluginId id, String name, String version, boolean enabled, boolean bundled) implements IdeaPluginDescriptor {
        public PluginId getPluginId() { return id; }
        public String getName() { return name; }
        public String getVersion() { return version; }
        public boolean isEnabled() { return enabled; }
        public boolean isBundled() { return bundled; }
    }

    public static IdeaPluginDescriptor getPlugin(PluginId id) {
        return id == null ? null : current().get(id);
    }

    public static boolean isPluginInstalled(PluginId id) {
        return getPlugin(id) != null;
    }

    public static boolean isDisabled(PluginId id) {
        Objects.requireNonNull(id, "pluginId");
        var loader = Thread.currentThread().getContextClassLoader();
        return loader != null && scope(loader).disabled.contains(id.getIdString());
    }

    public static IdeaPluginDescriptor[] getPlugins() {
        return current().values().toArray(IdeaPluginDescriptor[]::new);
    }

    public static synchronized void setDisabledPlugins(ClassLoader loader, Set<String> ids) {
        Objects.requireNonNull(loader);
        for (String id : ids) {
            if (id.isBlank() || id.length() > 512 || id.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid disabled plugin ID");
        }
        workers.put(loader, new Scope(Set.copyOf(ids)));
    }

    public static synchronized void release(ClassLoader loader) { workers.remove(loader); }

    private static synchronized Scope scope(ClassLoader loader) {
        return workers.computeIfAbsent(loader, ignored -> new Scope(Set.of()));
    }

    private static Map<PluginId, IdeaPluginDescriptor> current() {
        var loader = Thread.currentThread().getContextClassLoader();
        return loader == null ? Map.of() : scope(loader).descriptors(loader);
    }

    private static Map<PluginId, IdeaPluginDescriptor> read(ClassLoader loader, Set<String> disabled) {
        var result = new LinkedHashMap<PluginId, IdeaPluginDescriptor>();
        try {
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setAttribute("http://www.oracle.com/xml/jaxp/properties/maxElementDepth", "64");
            var builder = factory.newDocumentBuilder();
            var descriptors = loader.getResources("META-INF/plugin.xml");
            int remaining = 8 * 1024 * 1024;
            int count = 0;
            while (descriptors.hasMoreElements()) {
                if (++count > 128) throw new IOException("Too many plugin descriptors");
                URL url = descriptors.nextElement();
                if (!url.getProtocol().equals("file") && !url.toExternalForm().startsWith("jar:file:")) continue;
                var connection = url.openConnection();
                connection.setUseCaches(false);
                byte[] bytes;
                int limit = Math.min(1048576, remaining);
                try (var stream = connection.getInputStream()) {
                    bytes = stream.readNBytes(limit + 1);
                }
                if (bytes.length > limit) throw new IOException("Plugin metadata exceeds limits");
                remaining -= bytes.length;
                var root = builder.parse(new ByteArrayInputStream(bytes)).getDocumentElement();
                if (!root.getTagName().equals("idea-plugin")) continue;
                String name = field(root, "name");
                String id = field(root, "id");
                if (id.isEmpty()) id = name;
                if (id.isEmpty() || id.length() > 512 || id.chars().anyMatch(Character::isISOControl)) continue;
                var key = PluginId.getId(id);
                result.putIfAbsent(key, new Metadata(key, name.isEmpty() ? id : name, field(root, "version"),
                        !disabled.contains(id), isDistributionDescriptor(url, connection)));
            }
            return result;
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot read mounted plugin metadata", failure);
        }
    }

    // The bridge has no separate bundled-plugin catalog. Only a descriptor shipped in the
    // worker's own distribution artifact has bundled provenance here.
    private static boolean isDistributionDescriptor(URL descriptor, URLConnection connection) {
        var source = PluginManagerCore.class.getProtectionDomain().getCodeSource();
        if (source == null || !source.getLocation().getProtocol().equals("file")) return false;
        try {
            Path distribution = Path.of(source.getLocation().toURI()).normalize();
            Path origin;
            if (connection instanceof JarURLConnection jar) {
                if (!"META-INF/plugin.xml".equals(jar.getEntryName())) return false;
                origin = Path.of(jar.getJarFileURL().toURI()).normalize();
            } else {
                Path entry = Path.of(descriptor.toURI()).normalize();
                if (!entry.endsWith(Path.of("META-INF", "plugin.xml"))) return false;
                origin = entry.getParent().getParent();
            }
            return distribution.equals(origin);
        } catch (IllegalArgumentException | java.net.URISyntaxException invalid) {
            return false;
        }
    }

    private static String field(Element root, String tag) {
        for (var node = root.getFirstChild(); node != null; node = node.getNextSibling())
            if (node instanceof Element element && tag.equals(element.getTagName()))
                return element.getTextContent().strip();
        return "";
    }
}
