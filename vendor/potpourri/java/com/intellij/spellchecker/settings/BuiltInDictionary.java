package com.intellij.spellchecker.settings;

import com.intellij.openapi.project.Project;

public interface BuiltInDictionary {
    void openDictionaryInEditor(Project project);
    String getName();
}
