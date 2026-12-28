package com.intellij;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.function.Supplier;

public class AbstractBundle {
    public static final Companion Companion = new Companion();

    public static final class Companion {
        private Companion() {}

        public String message(ResourceBundle bundle, String key, Object... args) {
            return AbstractBundle.message(bundle, key, args);
        }

        public String messageOrNull(ResourceBundle bundle, String key, Object... args) {
            return AbstractBundle.messageOrNull(bundle, key, args);
        }
    }

    // ResourceBundle caches parsed messages. A second JVM-wide URL cache would keep a
    // plugin archive open after its window and URLClassLoader have been retired.
    private static final ResourceBundle.Control BUNDLE_CONTROL = new ResourceBundle.Control() {
        @Override public ResourceBundle newBundle(String baseName, Locale locale, String format,
                                                    ClassLoader loader, boolean reload)
                throws IOException, IllegalAccessException, InstantiationException {
            return super.newBundle(baseName, locale, format, loader, reload || "java.properties".equals(format));
        }
    };

    private final String path;
    private final ClassLoader loader;

    protected AbstractBundle(String path) {
        this.path = path;
        this.loader = getClass().getClassLoader();
    }

    public AbstractBundle(Class<?> owner, String path) {
        this.path = path;
        this.loader = owner.getClassLoader();
    }

    protected final ClassLoader getBundleClassLoader() { return loader; }

    public String getMessage(String key, Object... args) { return message(getResourceBundle(), key, args); }

    public Supplier<String> getLazyMessage(String key, Object... args) {
        return () -> getMessage(key, args);
    }

    /** Bridge bundles may opt in to properties supplied on the current worker classpath. */
    protected ClassLoader supplementaryPropertiesLoader() { return null; }

    public final ResourceBundle getResourceBundle() {
        var primary = getResourceBundle(loader);
        var supplement = supplementaryPropertiesLoader();
        return supplement == null ? primary : new SupplementaryBundle(primary, path, Locale.getDefault(), supplement);
    }

    public final ResourceBundle getResourceBundle(ClassLoader lookup) {
        return findBundle(path, lookup, BUNDLE_CONTROL);
    }

    protected ResourceBundle findBundle(String name, ClassLoader lookup, ResourceBundle.Control control) {
        return findBundle(name, lookup, control, Locale.getDefault());
    }

    protected final ResourceBundle findBundle(String name, ClassLoader lookup, ResourceBundle.Control control,
                                               Locale locale) {
        return ResourceBundle.getBundle(name, locale, lookup, control);
    }

    public static String message(ResourceBundle bundle, String key, Object... args) {
        String pattern;
        try {
            pattern = bundle.getString(key);
        } catch (MissingResourceException missing) {
            // A missing label must not close the view that shows it. The platform prints the key too.
            com.intellij.openapi.diagnostic.Logger.getInstance(AbstractBundle.class).warn(missing.getMessage());
            return "!" + key + "!";
        }
        return args.length == 0 ? pattern : MessageFormat.format(pattern, args);
    }

    public static ResourceBundle resolveBundle(ClassLoader loader, Locale locale, String name) {
        return ResourceBundle.getBundle(name, locale, loader, BUNDLE_CONTROL);
    }

    public static String messageOrDefault(ResourceBundle bundle, String key, String fallback, Object... args) {
        if (bundle == null) return fallback;
        if (bundle.containsKey(key)) return message(bundle, key, args);
        var pattern = fallback == null ? "!" + key + "!" : fallback;
        return args.length == 0 ? pattern : MessageFormat.format(pattern, args);
    }

    public static String messageOrNull(ResourceBundle bundle, String key, Object... args) {
        return bundle.containsKey(key) ? message(bundle, key, args) : null;
    }

    public String messageOrNull(String key, Object... args) {
        return getResourceBundle().containsKey(key) ? getMessage(key, args) : null;
    }

    public String messageOrDefault(String key, String fallback, Object... args) {
        String message = messageOrNull(key, args);
        if (message != null || fallback == null || args.length == 0) return message == null ? fallback : message;
        return MessageFormat.format(fallback, args);
    }

    public final boolean containsKey(String key) { return getResourceBundle().containsKey(key); }
    public final void clearLocaleCache() { ResourceBundle.clearCache(loader); }
}
