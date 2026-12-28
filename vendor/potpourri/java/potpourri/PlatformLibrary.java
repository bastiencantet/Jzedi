package potpourri;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarFile;

/**
 * Original IntelliJ Platform classes selected by script/api-resolve.
 * The archive is optional. Nothing is read until a lookup misses in the bridge.
 */
public final class PlatformLibrary {
    private static final String SERVICES = "META-INF/potpourri/services.tsv";
    private static final String REGISTRY = "misc/registry.properties";

    private PlatformLibrary() {}

    private static final class Archive {
        static final JarFile FILE = open();

        private static JarFile open() {
            URL marker = PlatformLibrary.class.getClassLoader().getResource(SERVICES);
            if (marker == null) return null;
            try {
                if (!(marker.openConnection() instanceof JarURLConnection connection)) return null;
                return new JarFile(java.nio.file.Path.of(connection.getJarFileURL().toURI()).toFile());
            } catch (IOException | java.net.URISyntaxException failure) {
                System.err.println("Cannot open the platform library (" + failure.getClass().getSimpleName() + ")");
                return null;
            }
        }
    }

    private static final class Services {
        static final Map<String, String> TABLE = read(SERVICES, line -> {
            String[] row = line.split("\t");
            return row.length == 3 ? new String[]{row[0] + ":" + row[1], row[2]} : null;
        });
    }

    private static final class Registry {
        // Descriptions and restart markers are metadata of a key, not registry values.
        static final Map<String, String> TABLE = read(REGISTRY, line -> {
            int equals = line.indexOf('=');
            if (equals < 1 || line.charAt(0) == '#') return null;
            String key = line.substring(0, equals).trim();
            if (key.endsWith(".description") || key.endsWith(".restartRequired")) return null;
            return new String[]{key, line.substring(equals + 1).trim()};
        });
    }

    private static Map<String, String> read(String name, java.util.function.Function<String, String[]> parse) {
        if (Archive.FILE == null) return Map.of();
        var entry = Archive.FILE.getEntry(name);
        if (entry == null) return Map.of();
        var result = new HashMap<String, String>();
        try (InputStream input = Archive.FILE.getInputStream(entry);
             var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                String[] row = parse.apply(line);
                if (row != null) result.putIfAbsent(row[0], row[1]);
            }
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException("Cannot read " + name, failure);
        }
        return result;
    }

    /** The implementation registered by the original platform descriptor, if its class was selected. */
    public static String service(boolean project, String type) {
        return Services.TABLE.get((project ? "project:" : "application:") + type);
    }

    /** The default of a platform registry key, or null for a key the platform does not define. */
    public static String registryDefault(String key) { return Registry.TABLE.get(key); }

    private static final class Libraries {
        static final java.util.Set<String> FILES = read("META-INF/potpourri/libraries", line -> new String[]{line, line}).keySet();

        /** Libraries that only the platform code brought into the shared loader. */
        static boolean contain(String entry) {
            URL found = PlatformLibrary.class.getClassLoader().getResource(entry);
            if (found == null || !found.getProtocol().equals("jar")) return false;
            String path = found.getPath();
            int end = path.indexOf("!/");
            return end > 0 && FILES.contains(path.substring(path.lastIndexOf('/', end) + 1, end));
        }
    }

    /** True for a class that only this archive or its libraries supply. Bridge classes keep precedence over plugins. */
    static boolean supplies(String entry) {
        if (Archive.FILE == null) return false;
        if (Archive.FILE.getEntry(entry) == null) return Libraries.contain(entry);
        try {
            var copies = PlatformLibrary.class.getClassLoader().getResources(entry);
            if (!copies.hasMoreElements()) return false;
            copies.nextElement();
            return !copies.hasMoreElements();
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException("Cannot locate " + entry, failure);
        }
    }
}
