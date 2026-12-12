package com.intellij.spellchecker.engine;

import com.intellij.spellchecker.dictionary.Dictionary;
import com.intellij.spellchecker.dictionary.EditableDictionary;
import com.intellij.spellchecker.dictionary.Loader;
import java.util.List;
import java.util.Set;

public interface SpellCheckerEngine {
    void loadDictionary(Loader loader);
    void addModifiableDictionary(EditableDictionary dictionary);
    void addDictionary(Dictionary dictionary);
    Transformation getTransformation();
    boolean isCorrect(String word);
    List<String> getSuggestions(String text, int limit, int maxMetrics);
    List<String> getVariants(String word);
    void reset();
    boolean isDictionaryLoad(String name);
    Set<String> getDictionaryNames();
    void removeDictionary(String name);
    void removeDictionariesRecursively(String directory);
}
