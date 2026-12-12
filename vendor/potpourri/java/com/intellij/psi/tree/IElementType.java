package com.intellij.psi.tree;

import com.intellij.lang.Language;

public class IElementType {
    private final String kind;
    private final Language language;
    public IElementType(String kind) { this(kind, null); }
    public IElementType(String kind, Language language) {
        this.kind = kind;
        this.language = language == null ? Language.ANY : language;
    }
    public final Language getLanguage() { return language; }
    @Override public String toString() { return kind; }
}
