package com.intellij.spellchecker.settings;

import com.intellij.openapi.extensions.ExtensionPointName;
import java.util.List;

public interface BuiltInDictionariesProvider {
    Companion Companion = new Companion();

    List<BuiltInDictionary> getDictionaries();

    static List<BuiltInDictionariesProvider> getAll() { return Companion.getAll(); }

    final class Companion {
        private static final ExtensionPointName<BuiltInDictionariesProvider> EP_NAME =
                new ExtensionPointName<>("com.intellij.spellchecker.builtInDictionariesProvider");

        private Companion() {}

        public ExtensionPointName<BuiltInDictionariesProvider> getEP_NAME() { return EP_NAME; }
        public List<BuiltInDictionariesProvider> getAll() { return EP_NAME.getExtensionList(); }
    }
}
