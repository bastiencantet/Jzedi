package com.intellij.json;

import com.intellij.lang.Language;

public class JsonLanguage extends Language {
    public static final JsonLanguage INSTANCE = new JsonLanguage();

    private JsonLanguage() {
        super("JSON", "application/json", "application/vnd.api+json", "application/hal+json", "application/ld+json");
    }

    protected JsonLanguage(String id, String... mimeTypes) {
        super(INSTANCE, id, mimeTypes);
    }

    @Override public boolean isCaseSensitive() { return true; }
    public boolean hasPermissiveStrings() { return false; }
}
