package com.intellij.lang;

import com.intellij.openapi.application.ApplicationManager;
import potpourri.WindowPool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Resolves language extensions in the calling worker with exact-language precedence. */
public class LanguageExtension<T> {
    private final String prefix;
    private final Class<T> contract;
    private final T fallback;

    public LanguageExtension(String point) {
        this(point, null, null);
    }

    /** The default applies when no language in the hierarchy has an extension. */
    public LanguageExtension(String point, T defaultImplementation) {
        this(point, null, defaultImplementation);
    }

    protected LanguageExtension(String point, Class<T> contract) {
        this(point, contract, null);
    }

    private LanguageExtension(String point, Class<T> contract, T fallback) {
        prefix = "@" + Objects.requireNonNull(point) + ":";
        this.contract = contract;
        this.fallback = fallback;
    }

    protected final String declaredImplementation(Language language) {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        for (var candidate = language; candidate != null; candidate = candidate.getBaseLanguage()) {
            String id = candidate.getID();
            if (id.isEmpty() || id.indexOf(':') >= 0) continue;
            var declared = application.declaredImplementations(prefix + id + ":");
            if (declared.size() > 1) throw new IllegalStateException("Conflicting " + prefix + " declarations for " + id);
            if (!declared.isEmpty()) return declared.get(0);
        }
        return null;
    }

    public T forLanguage(Language language) {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        var loader = WindowPool.pluginCallerLoader();
        if (contract != null) {
            // Typed single-valued points keep the existing declaration and conflict rules.
            String implementation = declaredImplementation(language);
            return implementation == null ? fallback : load(application, loader, implementation);
        }

        for (String id : languageKeys(language)) {
            var candidates = extensionsFor(application, loader, id);
            if (!candidates.isEmpty()) return candidates.get(0);
        }
        return fallback;
    }

    public List<T> allForLanguage(Language language) {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        var loader = WindowPool.pluginCallerLoader();
        var result = new ArrayList<T>();
        for (String id : languageKeys(language)) {
            result.addAll(extensionsFor(application, loader, id));
        }
        return List.copyOf(result);
    }

    public void addExplicitExtension(Language language, T extension) {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        application.getService(ExplicitExtensions.class).add(this, registrationKey(language), checked(extension));
        clearCache();
    }

    public void removeExplicitExtension(Language language, T extension) {
        String id = registrationKey(language);
        Objects.requireNonNull(extension);
        var application = (ApplicationManager) ApplicationManager.getApplication();
        var explicit = application.getServiceIfCreated(ExplicitExtensions.class);
        if (explicit != null) explicit.remove(this, id, extension);
        clearCache();
    }

    /** Lookups are uncached here. SDK subclasses use this hook to invalidate their derived caches. */
    public void clearCache() {}

    protected boolean includesAny() { return false; }

    private static String languageKey(Language language) {
        return language == Language.ANY ? "any" : language.getID();
    }

    private static boolean validKey(String key) {
        return !key.isEmpty() && key.indexOf(':') < 0;
    }

    private static String registrationKey(Language language) {
        String key = languageKey(Objects.requireNonNull(language));
        if (!validKey(key)) throw new IllegalArgumentException("Invalid extension language key: " + key);
        return key;
    }

    private LinkedHashSet<String> languageKeys(Language language) {
        var ids = new LinkedHashSet<String>();
        for (var candidate = Objects.requireNonNull(language); candidate != null; candidate = candidate.getBaseLanguage()) {
            String key = languageKey(candidate);
            if (validKey(key)) ids.add(key);
        }
        if (includesAny()) ids.add(languageKey(Language.ANY));
        return ids;
    }

    private List<T> extensionsFor(ApplicationManager application, ClassLoader loader, String id) {
        var result = new ArrayList<T>();
        var explicit = application.getServiceIfCreated(ExplicitExtensions.class);
        if (explicit != null) {
            for (Object value : explicit.list(this, id)) result.add(checked(value));
        }
        for (String implementation : application.declaredImplementations(prefix + id + ":")) {
            result.add(load(application, loader, implementation));
        }
        return result;
    }

    private T load(ApplicationManager application, ClassLoader loader, String implementation) {
        try {
            var type = Class.forName(implementation, false, loader);
            if (contract != null) return application.getService(type.asSubclass(contract));
            return checked(application.getService(type));
        } catch (ClassNotFoundException | ClassCastException failure) {
            throw new IllegalStateException("Cannot resolve language extension " + implementation, failure);
        }
    }

    @SuppressWarnings("unchecked")
    private T checked(Object value) {
        Objects.requireNonNull(value);
        return contract == null ? (T) value : contract.cast(value);
    }

    /** This registry belongs to an application scope and is released with the worker's services. */
    private static final class ExplicitExtensions {
        private final Map<LanguageExtension<?>, Map<String, List<Object>>> entries = new IdentityHashMap<>();

        synchronized void add(LanguageExtension<?> owner, String id, Object extension) {
            entries.computeIfAbsent(owner, key -> new HashMap<>())
                    .computeIfAbsent(id, key -> new ArrayList<>()).add(extension);
        }

        synchronized void remove(LanguageExtension<?> owner, String id, Object extension) {
            var byLanguage = entries.get(owner);
            if (byLanguage == null) return;
            var list = byLanguage.get(id);
            if (list == null) return;
            list.remove(extension);
            if (list.isEmpty()) byLanguage.remove(id);
            if (byLanguage.isEmpty()) entries.remove(owner);
        }

        synchronized List<Object> list(LanguageExtension<?> owner, String id) {
            var byLanguage = entries.get(owner);
            return byLanguage == null ? List.of() : List.copyOf(byLanguage.getOrDefault(id, List.of()));
        }
    }
}
