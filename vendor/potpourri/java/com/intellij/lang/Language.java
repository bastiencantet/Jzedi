package com.intellij.lang;

import com.intellij.openapi.fileTypes.PlainTextLanguage;
import java.util.*;

/** Language identity for editor metadata. No parser or language service is implied. */
public abstract class Language {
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
            define("XML", "xml");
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
    protected Language(String id) { this(id, new String[0]); }
    protected Language(String id, String... mimeTypes) {
        this(null, id, mimeTypes);
    }
    protected Language(Language baseLanguage, String id, String... mimeTypes) {
        this.baseLanguage = baseLanguage;
        this.id = Objects.requireNonNull(id);
        this.mimeTypes = mimeTypes.clone();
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
