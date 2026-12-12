package com.intellij.openapi.fileTypes;

import com.intellij.lang.Language;

public final class PlainTextLanguage extends Language {
    public static final PlainTextLanguage INSTANCE = new PlainTextLanguage();

    private PlainTextLanguage() {
        super("TEXT", "text/plain");
    }

    @Override public String getDisplayName() {
        return "Plain text";
    }
}
