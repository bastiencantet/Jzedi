package potpourri;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Shares the host API and lets the primary plugin replace marked host fallback classes. */
class PluginClassLoader extends URLClassLoader {
    static { registerAsParallelCapable(); }

    private final ConcurrentHashMap<String, Boolean> fallbackPackages = new ConcurrentHashMap<>();
    private final Set<Path> primary;

    PluginClassLoader(URL[] urls, URL[] primary, ClassLoader parent) {
        super(urls, parent);
        var paths = new HashSet<Path>();
        for (URL url : primary) paths.add(filePath(url));
        this.primary = Set.copyOf(paths);
    }

    static URL[] below(URL[] urls, Path root) {
        Path normalized = root.normalize();
        return Arrays.stream(urls).filter(url -> filePath(url).startsWith(normalized)).toArray(URL[]::new);
    }

    static PluginClassLoader forAction(String[] args) throws IOException {
        if (args.length <= 6 || !args[6].equals("--plugin-jars")) return null;
        int count = args.length - 8;
        if (count < 1 || count > 128) throw new IOException("Invalid action library count");
        int owned = Integer.parseInt(args[7]);
        if (owned < 1 || owned > count) throw new IOException("Invalid primary action library count");
        URL[] urls = new URL[count];
        for (int i = 0; i < count; i++) urls[i] = Path.of(args[i + 8]).toUri().toURL();
        return new PluginClassLoader(urls, Arrays.copyOf(urls, owned), PluginClassLoader.class.getClassLoader());
    }

    private static Path filePath(URL url) {
        return Path.of(URI.create(url.toExternalForm())).normalize();
    }

    private static boolean hostFallbackPackage(String name) {
        var host = PluginClassLoader.class;
        try {
            Class<?> metadata = Class.forName(name + ".package-info", false, host.getClassLoader());
            var source = metadata.getProtectionDomain().getCodeSource();
            return source != null && source.equals(host.getProtectionDomain().getCodeSource())
                    && metadata.isAnnotationPresent(PluginFallbackPackage.class);
        } catch (ClassNotFoundException absent) {
            return false;
        }
    }

    private boolean primaryFallback(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || name.endsWith(".package-info") || primary.isEmpty()) return false;
        String pack = name.substring(0, dot);
        if (!fallbackPackages.computeIfAbsent(pack, PluginClassLoader::hostFallbackPackage)) return false;
        return hasPrimaryClass(name.replace('.', '/') + ".class");
    }

    protected boolean hasPrimaryClass(String entry) {
        URL resource = findResource(entry);
        if (resource == null) return false;
        try {
            return resource.openConnection() instanceof JarURLConnection jar
                    && primary.contains(filePath(jar.getJarFileURL()));
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException("Cannot identify the plugin class source: " + entry, failure);
        }
    }

    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> type = findLoadedClass(name);
            if (type == null) {
                if (!primaryFallback(name)) return super.loadClass(name, resolve);
                type = findClass(name);
            }
            if (resolve) resolveClass(type);
            return type;
        }
    }
}
