package com.intellij.spellchecker.state;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.spellchecker.dictionary.EditableDictionary;
import com.intellij.spellchecker.dictionary.UserDictionary;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public class DictionaryState implements PersistentStateComponent<DictionaryState> {
    public static final String NAME_ATTRIBUTE = "name";
    public Set<String> words = new LinkedHashSet<>();
    public String name;
    private EditableDictionary dictionary;

    public DictionaryState() {}
    public DictionaryState(EditableDictionary value) { setDictionary(value); }

    public synchronized void setDictionary(EditableDictionary value) {
        dictionary = Objects.requireNonNull(value);
        name = dictionary.getName();
        synchronizeWords();
    }

    private void synchronizeWords() {
        if (dictionary != null) words = new LinkedHashSet<>(dictionary.getWords());
    }

    public synchronized EditableDictionary getDictionary() {
        if (dictionary == null) dictionary = new UserDictionary(Objects.requireNonNull(name), words);
        return dictionary;
    }

    @Override public synchronized DictionaryState getState() {
        synchronizeWords();
        return this;
    }

    @Override public synchronized void loadState(DictionaryState state) {
        String loadedName = state.name;
        if (loadedName == null) loadedName = Objects.requireNonNull(name);
        var loaded = new UserDictionary(loadedName, state.words);
        if (dictionary != null && loadedName.equals(dictionary.getName())) {
            dictionary.replaceAll(loaded.getEditableWords());
        } else {
            dictionary = loaded;
        }
        name = loadedName;
        synchronizeWords();
    }
}
