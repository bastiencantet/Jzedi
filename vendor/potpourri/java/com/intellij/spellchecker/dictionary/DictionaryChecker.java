package com.intellij.spellchecker.dictionary;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;

public interface DictionaryChecker {
    ExtensionPointName<DictionaryChecker> EP_NAME =
            new ExtensionPointName<>("com.intellij.spellchecker.dictionary.checker");

    boolean isCorrect(Project project, String word);
}
