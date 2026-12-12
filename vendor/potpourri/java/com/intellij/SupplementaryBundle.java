package com.intellij;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import java.util.Set;

final class SupplementaryBundle extends ResourceBundle {
    private static final int MAX_PROPERTY_BYTES = 256 * 1024;
    private static final Control PROPERTIES = Control.getNoFallbackControl(Control.FORMAT_PROPERTIES);
    private final ResourceBundle primary;
    private final String name;
    private final Locale locale;
    private final WeakReference<ClassLoader> loader;
    private Map<String, Object> values;

    SupplementaryBundle(ResourceBundle primary, String name, Locale locale, ClassLoader loader) {
        this.primary = primary;
        this.name = name;
        this.locale = locale;
        this.loader = new WeakReference<>(loader);
    }

    @Override public String getBaseBundleName() { return name; }
    @Override public Locale getLocale() { return primary.getLocale(); }

    @Override protected Object handleGetObject(String key) {
        if (primary.containsKey(key)) return primary.getObject(key);
        Object value = properties().get(key);
        return value != null ? value : primary.getObject(key);
    }

    @Override public boolean containsKey(String key) {
        return primary.containsKey(key) || properties().containsKey(key);
    }

    @Override public Enumeration<String> getKeys() { return Collections.enumeration(handleKeySet()); }

    @Override protected Set<String> handleKeySet() {
        var keys = new HashSet<>(primary.keySet());
        keys.addAll(properties().keySet());
        return keys;
    }

    private synchronized Map<String, Object> properties() {
        if (values != null) return values;
        var worker = loader.get();
        if (worker == null) {
            values = Map.of();
            return values;
        }
        var found = new LinkedHashMap<String, Object>();
        for (var candidate : PROPERTIES.getCandidateLocales(name, locale)) {
            String resource = PROPERTIES.toResourceName(PROPERTIES.toBundleName(name, candidate), "properties");
            var url = worker.getResource(resource);
            if (url == null || !(url.getProtocol().equals("file")
                    || (url.getProtocol().equals("jar") && url.getFile().startsWith("file:")))) continue;
            try {
                var connection = url.openConnection();
                connection.setUseCaches(false);
                try (var stream = connection.getInputStream()) {
                    byte[] data = stream.readNBytes(MAX_PROPERTY_BYTES + 1);
                    if (data.length > MAX_PROPERTY_BYTES) {
                        throw new IOException("Supplementary resource exceeds its byte limit");
                    }
                    var bundle = new PropertyResourceBundle(new ByteArrayInputStream(data));
                    for (String key : bundle.keySet()) found.putIfAbsent(key, bundle.getObject(key));
                }
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot read supplementary bundle " + resource, failure);
            }
        }
        values = Map.copyOf(found);
        return values;
    }
}
