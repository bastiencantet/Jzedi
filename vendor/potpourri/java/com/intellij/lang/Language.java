package com.intellij.lang;

import com.intellij.openapi.fileTypes.PlainTextLanguage;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Language identity for editor metadata. No parser or language service is implied. */
public abstract class Language {
    // The association lives on the defining class, so a host table cannot pin a plugin loader.
    private static final ClassValue<AtomicReference<Language>> INSTANCES = new ClassValue<>() {
        @Override protected AtomicReference<Language> computeValue(Class<?> type) {
            return new AtomicReference<>();
        }
    };

    public static final Language ANY = new Language("") {};

    // Defer subclass singletons until Language itself has finished initialization.
    private static final class Registry {
        private static final Map<String, Language> known = new LinkedHashMap<>();
        private static final Map<String, Language> extensions = new HashMap<>();
        static {
            define(PlainTextLanguage.INSTANCE, "txt", "text");
            define("JAVA", "java");
            define("kotlin", "kt", "kts");
            define("JavaScript", "js", "mjs", "cjs");
            define("TypeScript", "ts", "mts", "cts");
            define("Python", "py", "pyi");
            define("Rust", "rs");
            define(com.intellij.json.JsonLanguage.INSTANCE, "json");
            define(org.jetbrains.yaml.YAMLLanguage.INSTANCE, "yaml", "yml");
            define(com.intellij.lang.xml.XMLLanguage.INSTANCE, "xml");
            define("HTML", "html", "htm");
            define("CSS", "css");
        }
        private static void define(String id, String... suffixes) {
            define(new Language(id) {}, suffixes);
        }
        private static void define(Language language, String... suffixes) {
            known.put(language.getID(), language);
            for (String suffix : suffixes) extensions.put(suffix, language);
        }
    }
    private final Language baseLanguage;
    private final String id;
    private final String[] mimeTypes;
    private final List<WeakReference<Language>> dialects = new ArrayList<>();
    protected Language(String id) { this(id, new String[0]); }
    protected Language(String id, String... mimeTypes) {
        this(null, id, mimeTypes);
    }
    protected Language(Language baseLanguage, String id, String... mimeTypes) {
        this.baseLanguage = baseLanguage;
        this.id = Objects.requireNonNull(id);
        this.mimeTypes = mimeTypes.clone();
        INSTANCES.get(getClass()).compareAndSet(null, this);
        if (baseLanguage != null) baseLanguage.addDialect(this);
    }

    public static <T extends Language> T findInstance(Class<T> type) {
        if (type == null) throw new IllegalArgumentException("Expected a language class");
        return type.cast(INSTANCES.get(type).get());
    }

    protected void registerDialect(Language dialect) { addDialect(dialect); }

    private synchronized void addDialect(Language dialect) {
        Objects.requireNonNull(dialect);
        dialects.removeIf(reference -> reference.get() == null);
        for (var reference : dialects) if (reference.get() == dialect) return;
        dialects.add(new WeakReference<>(dialect));
    }

    public synchronized void unregisterDialect(Language dialect) {
        Objects.requireNonNull(dialect);
        dialects.removeIf(reference -> reference.get() == null || reference.get() == dialect);
    }

    public synchronized List<Language> getDialects() {
        var caller = potpourri.WindowPool.pluginCallerLoader();
        var result = new ArrayList<Language>();
        for (var it = dialects.iterator(); it.hasNext();) {
            var dialect = it.next().get();
            if (dialect == null) {
                it.remove();
                continue;
            }
            // A platform language can be shared by independent plugin windows.
            var owner = dialect.getClass().getClassLoader();
            if (owner == getClass().getClassLoader() || owner == caller) result.add(dialect);
        }
        return List.copyOf(result);
    }

    public String[] getMimeTypes() { return mimeTypes.clone(); }
    public final String getID() { return id; }
    public Language getBaseLanguage() { return baseLanguage; }
    public final boolean is(Language language) { return this == language; }
    public final boolean isKindOf(Language language) {
        for (Language candidate = this; candidate != null; candidate = candidate.baseLanguage) {
            if (candidate == language) return true;
        }
        return false;
    }
    public final boolean isKindOf(String languageId) {
        for (Language candidate = this; candidate != null; candidate = candidate.baseLanguage) {
            if (candidate.id.equals(languageId)) return true;
        }
        return false;
    }
    public com.intellij.openapi.fileTypes.LanguageFileType getAssociatedFileType() {
        return com.intellij.openapi.fileTypes.FileTypeRegistry.getInstance().findFileTypeByLanguage(this);
    }

    public String getDisplayName() { return id; }
    public boolean isCaseSensitive() { return baseLanguage != null && baseLanguage.isCaseSensitive(); }
    public static Language findLanguageByID(String id) { return Registry.known.get(id); }
    public static Collection<Language> getRegisteredLanguages() { return Collections.unmodifiableCollection(Registry.known.values()); }
    public static Language forFileName(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? Registry.known.get("TEXT")
            : Registry.extensions.getOrDefault(name.substring(dot + 1).toLowerCase(Locale.ROOT), Registry.known.get("TEXT"));
    }
}
