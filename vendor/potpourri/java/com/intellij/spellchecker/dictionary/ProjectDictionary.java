package com.intellij.spellchecker.dictionary;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public final class ProjectDictionary implements EditableDictionary {
    public static final String DEFAULT_CURRENT_DICT_NAME = "project";
    private final LinkedHashMap<String, EditableDictionary> dictionaries = new LinkedHashMap<>();
    private String activeName;

    public ProjectDictionary() { this(Set.of()); }
    public ProjectDictionary(Set<EditableDictionary> dictionaries) {
        replaceDictionaries(dictionaries);
    }

    public synchronized void replaceDictionaries(Set<EditableDictionary> replacement) {
        var next = new LinkedHashMap<String, EditableDictionary>();
        for (var dictionary : replacement) {
            if (next.putIfAbsent(dictionary.getName(), dictionary) != null)
                throw new IllegalArgumentException("Duplicate project dictionary " + dictionary.getName());
        }
        dictionaries.clear();
        dictionaries.putAll(next);
    }

    @Override public String getName() { return "project"; }
    public synchronized void setActiveName(String name) { activeName = name; }

    private EditableDictionary ensureActive() {
        if (activeName == null) activeName = DEFAULT_CURRENT_DICT_NAME;
        return dictionaries.computeIfAbsent(activeName, UserDictionary::new);
    }

    @Override public synchronized Boolean contains(String word) {
        Objects.requireNonNull(word);
        Boolean result = null;
        for (var dictionary : dictionaries.values()) {
            Boolean found = dictionary.contains(word);
            if (Boolean.TRUE.equals(found)) return true;
            if (Boolean.FALSE.equals(found)) result = false;
        }
        return result;
    }

    @Override public synchronized Set<String> getWords() {
        var result = new LinkedHashSet<String>();
        for (var dictionary : dictionaries.values()) result.addAll(dictionary.getWords());
        return Set.copyOf(result);
    }

    @Override public synchronized Set<String> getEditableWords() {
        var active = dictionaries.get(activeName);
        return active == null ? Set.of() : active.getEditableWords();
    }

    @Override public synchronized Set<String> getCamelCaseWords() {
        var active = dictionaries.get(activeName);
        return active == null ? Set.of() : active.getCamelCaseWords();
    }

    public synchronized Set<EditableDictionary> getDictionaries() { return Set.copyOf(dictionaries.values()); }
    @Override public synchronized void addToDictionary(String word) { ensureActive().addToDictionary(word); }
    @Override public synchronized void addToDictionary(Collection<String> words) { ensureActive().addToDictionary(words); }
    @Override public synchronized void replaceAll(Collection<String> words) { ensureActive().replaceAll(words); }

    @Override public synchronized void removeFromDictionary(String word) {
        var active = dictionaries.get(activeName);
        if (active != null) active.removeFromDictionary(word);
    }

    @Override public synchronized void clear() {
        var active = dictionaries.get(activeName);
        if (active != null) active.clear();
    }
}
