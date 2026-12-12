package com.intellij.spellchecker.dictionary;

import java.util.Collection;
import java.util.Set;

public interface EditableDictionary extends Dictionary {
    void addToDictionary(String word);
    void removeFromDictionary(String word);
    void addToDictionary(Collection<String> words);
    void replaceAll(Collection<String> words);
    void clear();
    Set<String> getEditableWords();
    Set<String> getCamelCaseWords();
}
