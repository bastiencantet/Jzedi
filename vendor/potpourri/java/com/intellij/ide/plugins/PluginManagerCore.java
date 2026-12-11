package com.intellij.ide.plugins;

import com.intellij.openapi.extensions.PluginId;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/** A worker can only report plugins actually mounted on its classpath. */
public final class PluginManagerCore {
    private PluginManagerCore() {}

    // Values must not retain classes or objects from the window loader.
    private static final Map<ClassLoader, Map<PluginId, IdeaPluginDescriptor>> loaded = new WeakHashMap<>();
    private record Metadata(PluginId id, String name, String version) implements IdeaPluginDescriptor {
        public PluginId getPluginId() { return id; }
        public String getName() { return name; }
        public String getVersion() { return version; }
        public boolean isEnabled() { return true; }
    }

    public static IdeaPluginDescriptor getPlugin(PluginId id) {
        return id == null ? null : current().get(id);
    }

    public static boolean isPluginInstalled(PluginId id) {
        return getPlugin(id) != null;
    }

    public static IdeaPluginDescriptor[] getPlugins() {
        return current().values().toArray(IdeaPluginDescriptor[]::new);
    }

    public static synchronized void release(ClassLoader loader) { loaded.remove(loader); }

    private static Map<PluginId, IdeaPluginDescriptor> current() {
        var loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) return Map.of();
        synchronized (PluginManagerCore.class) {
            var existing = loaded.get(loader);
            if (existing != null) return existing;
        }
        var result = read(loader);
        synchronized (PluginManagerCore.class) {
            return loaded.computeIfAbsent(loader, ignored -> result);
        }
    }

    private static Map<PluginId, IdeaPluginDescriptor> read(ClassLoader loader) {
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
                result.putIfAbsent(key, new Metadata(key, name.isEmpty() ? id : name, field(root, "version")));
            }
            return result;
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot read mounted plugin metadata", failure);
        }
    }

    private static String field(Element root, String tag) {
        for (var node = root.getFirstChild(); node != null; node = node.getNextSibling())
            if (node instanceof Element element && tag.equals(element.getTagName()))
                return element.getTextContent().strip();
        return "";
    }
}
