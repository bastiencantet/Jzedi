package com.intellij.spellchecker;

import com.intellij.spellchecker.dictionary.EditableDictionary;

public interface DictionaryLayer {
    EditableDictionary getDictionary();
    String getName();
}
