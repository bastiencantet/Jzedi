package potpourri;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Shares the host API and lets the primary plugin replace marked host fallback classes. */
class PluginClassLoader extends URLClassLoader {
    static { registerAsParallelCapable(); }

    private final ConcurrentHashMap<String, Boolean> fallbackPackages = new ConcurrentHashMap<>();
    private final Set<Path> primary;
    private final Map<Path, Provider> owners = new LinkedHashMap<>();
    private final List<Provider> providers = new ArrayList<>();

    PluginClassLoader(URL[] urls, URL[] primary, ClassLoader parent) {
        super(urls, parent);
        var paths = new HashSet<Path>();
        for (URL url : primary) paths.add(filePath(url));
        this.primary = Set.copyOf(paths);
        if (primary.length != 0 && urls.length > primary.length) {
            try {
                isolateProviders(urls, filePath(primary[0]));
            } catch (IOException failure) {
                try { closeProviders(); } catch (IOException close) { failure.addSuppressed(close); }
                throw new java.io.UncheckedIOException("Invalid private provider layout", failure);
            }
        }
    }

    // Only the host creates dependency-N directories beside the primary distribution.
    // Never derive class paths from a descriptor or a provider's manifest.
    private void isolateProviders(URL[] urls, Path first) throws IOException {
        var groups = new LinkedHashMap<Path, List<URL>>();
        for (URL url : urls) {
            Path path = filePath(url);
            if (primary.contains(path)) continue;
            Path base = first.getParent();
            while (base != null && !path.startsWith(base)) base = base.getParent();
            if (base == null) continue;
            Path relative = base.relativize(path);
            if (relative.getNameCount() < 2 || !relative.getName(0).toString().matches("dependency-[0-9]+")) continue;
            Path group = base.resolve(relative.getName(0));
            groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(url);
        }
        if (groups.size() > 12) throw new IOException("Too many provider loaders");
        for (var entry : groups.entrySet()) {
            if (!entry.getKey().getFileName().toString().equals("dependency-" + providers.size()))
                throw new IOException("Unexpected provider order");
            var provider = new Provider(entry.getValue().toArray(URL[]::new), this);
            providers.add(provider);
            for (URL url : entry.getValue()) owners.put(filePath(url), provider);
        }
        int index = 0;
        for (Path group : groups.keySet()) {
            Path links = group.resolve(".potpourri-links");
            if (!Files.isRegularFile(links, LinkOption.NOFOLLOW_LINKS) || Files.size(links) > 64)
                throw new IOException("Missing or invalid provider graph");
            var provider = providers.get(index++);
            for (String id : Files.readAllLines(links)) {
                if (!id.matches("[0-9]{1,2}") || Integer.parseInt(id) >= providers.size())
                    throw new IOException("Invalid provider edge");
                var target = providers.get(Integer.parseInt(id));
                if (target == provider || provider.imports.contains(target))
                    throw new IOException("Invalid duplicate or self dependency");
                provider.imports.add(target);
            }
        }
        var pending = new HashSet<>(providers);
        while (!pending.isEmpty()) {
            if (!pending.removeIf(p -> Collections.disjoint(p.imports, pending)))
                throw new IOException("Circular provider imports");
        }
    }

    private static Path archive(URL resource) {
        try {
            return resource != null && resource.openConnection() instanceof JarURLConnection jar
                    ? filePath(jar.getJarFileURL()) : null;
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException("Cannot identify a class source", failure);
        }
    }

    boolean owns(ClassLoader loader) {
        return loader == this || providers.contains(loader);
    }

    @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (!owners.isEmpty()) {
            URL resource = super.findResource(name.replace('.', '/') + ".class");
            var provider = owners.get(archive(resource));
            if (provider != null) return provider.loadClass(name);
        }
        return super.findClass(name);
    }

    private Class<?> fallback(String name) throws ClassNotFoundException {
        Path source = archive(super.findResource(name.replace('.', '/') + ".class"));
        if (source != null && (primary.contains(source) || owners.containsKey(source)))
            throw new ClassNotFoundException(name);
        return loadClass(name);
    }

    private static final class Provider extends URLClassLoader {
        static { registerAsParallelCapable(); }
        private final PluginClassLoader root;
        private final List<Provider> imports = new ArrayList<>();

        Provider(URL[] urls, PluginClassLoader root) {
            super(urls, root.getParent());
            this.root = root;
        }

        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            try {
                return super.findClass(name);
            } catch (ClassNotFoundException absent) {
                for (Provider dependency : imports) {
                    try { return dependency.loadClass(name); }
                    catch (ClassNotFoundException missing) { /* Try the next declared import. */ }
                }
                return root.fallback(name);
            }
        }

        @Override public URL findResource(String name) {
            URL local = super.findResource(name);
            if (local != null) return local;
            for (Provider dependency : imports) {
                URL resource = dependency.findResource(name);
                if (resource != null) return resource;
            }
            return null;
        }

        @Override public Enumeration<URL> findResources(String name) throws IOException {
            var result = new LinkedHashSet<>(Collections.list(super.findResources(name)));
            for (Provider dependency : imports)
                result.addAll(Collections.list(dependency.findResources(name)));
            return Collections.enumeration(result);
        }
    }

    private void closeProviders() throws IOException {
        IOException failure = null;
        for (Provider provider : providers) {
            try { provider.close(); }
            catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        if (failure != null) throw failure;
    }

    @Override public void close() throws IOException {
        try { closeProviders(); } finally { super.close(); }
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

    // A plugin archive may contain its own version of a class that the optional library also has.
    private boolean ownsPlatformCopy(String name) {
        if (primary.isEmpty()) return false;
        String entry = name.replace('.', '/') + ".class";
        return PlatformLibrary.supplies(entry) && hasPrimaryClass(entry);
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
                if (!primaryFallback(name) && !ownsPlatformCopy(name)) return super.loadClass(name, resolve);
                type = findClass(name);
            }
            if (resolve) resolveClass(type);
            return type;
        }
    }
}
