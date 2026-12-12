package com.intellij.spellchecker.dictionary;

import com.intellij.openapi.extensions.ExtensionPointName;

public interface CustomDictionaryProvider {
    ExtensionPointName<CustomDictionaryProvider> EP_NAME =
            new ExtensionPointName<>("com.intellij.spellchecker.dictionary.customDictionaryProvider");
    Dictionary get(String path);
    boolean isApplicable(String path);
    default String getDictionaryType() { return ""; }
}
