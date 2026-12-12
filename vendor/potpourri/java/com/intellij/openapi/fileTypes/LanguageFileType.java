package com.intellij.openapi.fileTypes;

import com.intellij.lang.Language;

public abstract class LanguageFileType implements FileType {
    private final Language language;
    private final boolean secondary;

    protected LanguageFileType(Language language) { this(language, false); }

    protected LanguageFileType(Language language, boolean secondary) {
        this.language = java.util.Objects.requireNonNull(language);
        this.secondary = secondary;
    }
    public final Language getLanguage() { return language; }
    public boolean isBinary() { return false; }
    public boolean isSecondary() { return secondary; }
}
