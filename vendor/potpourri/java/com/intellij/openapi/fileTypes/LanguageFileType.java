package com.intellij.openapi.fileTypes;

import com.intellij.lang.Language;

public abstract class LanguageFileType implements FileType {
    private final Language language;
    protected LanguageFileType(Language language) { this.language = java.util.Objects.requireNonNull(language); }
    public final Language getLanguage() { return language; }
    public boolean isBinary() { return false; }
}
