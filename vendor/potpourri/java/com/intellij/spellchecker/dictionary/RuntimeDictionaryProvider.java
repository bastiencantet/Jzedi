package com.intellij.spellchecker.dictionary;

import com.intellij.openapi.extensions.ExtensionPointName;

public interface RuntimeDictionaryProvider {
    ExtensionPointName<RuntimeDictionaryProvider> EP_NAME =
            new ExtensionPointName<>("com.intellij.spellchecker.dictionary.runtimeDictionaryProvider");

    Dictionary[] getDictionaries();
}
