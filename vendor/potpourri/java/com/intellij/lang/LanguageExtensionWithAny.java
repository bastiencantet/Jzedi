package com.intellij.lang;

/** Includes extensions registered for the platform-wide language after language-specific results. */
public class LanguageExtensionWithAny<T> extends LanguageExtension<T> {
    public LanguageExtensionWithAny(String point) {
        super(point);
    }

    @Override protected boolean includesAny() { return true; }
}
