package com.intellij.lang;

import java.util.*;

/** Language identity for editor metadata. No parser or language service is implied. */
public abstract class Language {
    private static final Map<String, Language> known = new LinkedHashMap<>();
    private static final Map<String, Language> extensions = new HashMap<>();
    public static final Language ANY = new Language("") {};
    static {
        define("TEXT", "txt", "text");
        define("JAVA", "java");
        define("kotlin", "kt", "kts");
        define("JavaScript", "js", "mjs", "cjs");
        define("TypeScript", "ts", "mts", "cts");
        define("Python", "py", "pyi");
        define("Rust", "rs");
        define("JSON", "json");
        define("yaml", "yaml", "yml");
        define("XML", "xml");
        define("HTML", "html", "htm");
        define("CSS", "css");
    }
    private final String id;
    private final String[] mimeTypes;
    protected Language(String id) { this(id, new String[0]); }
    protected Language(String id, String... mimeTypes) {
        this.id = Objects.requireNonNull(id);
        this.mimeTypes = mimeTypes.clone();
    }
    public String[] getMimeTypes() { return mimeTypes.clone(); }
    private static void define(String id, String... suffixes) {
        Language language = new Language(id) {};
        known.put(id, language);
        for (String suffix : suffixes) extensions.put(suffix, language);
    }
    public final String getID() { return id; }
    public String getDisplayName() { return id; }
    public static Language findLanguageByID(String id) { return known.get(id); }
    public static Collection<Language> getRegisteredLanguages() { return Collections.unmodifiableCollection(known.values()); }
    public static Language forFileName(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? known.get("TEXT")
            : extensions.getOrDefault(name.substring(dot + 1).toLowerCase(Locale.ROOT), known.get("TEXT"));
    }
}
