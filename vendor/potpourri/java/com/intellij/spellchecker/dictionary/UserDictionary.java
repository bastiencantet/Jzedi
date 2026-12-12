package com.intellij.spellchecker.dictionary;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class UserDictionary implements EditableDictionary {
    private final String name;
    private final Set<String> words = new LinkedHashSet<>();

    public UserDictionary(String name) { this(name, Set.of()); }

    public UserDictionary(String name, Collection<String> words) {
        this.name = Objects.requireNonNull(name);
        addToDictionary(words);
    }

    @Override public String getName() { return name; }

    @Override public synchronized Boolean contains(String word) {
        Objects.requireNonNull(word);
        if (words.contains(word)) return true;
        if (!word.isEmpty() && (isUpperCase(word) || Character.isUpperCase(word.codePointAt(0)))
                && words.contains(word.toLowerCase(Locale.ROOT))) return true;
        return null;
    }

    @Override public synchronized Set<String> getWords() { return Set.copyOf(words); }
    @Override public Set<String> getEditableWords() { return getWords(); }

    @Override public synchronized Set<String> getCamelCaseWords() {
        var mixed = new LinkedHashSet<String>();
        for (String word : words) {
            if (word.length() > 1 && !isUpperCase(word)) {
                String tail = word.substring(1);
                if (!tail.equals(tail.toLowerCase(Locale.ROOT))) mixed.add(word);
            }
        }
        return Set.copyOf(mixed);
    }

    private static boolean isUpperCase(String word) { return word.equals(word.toUpperCase(Locale.ROOT)); }

    @Override public synchronized void addToDictionary(String word) {
        if (word != null) words.add(word);
    }

    @Override public synchronized void addToDictionary(Collection<String> values) {
        if (values != null) values.forEach(this::addToDictionary);
    }

    @Override public synchronized void removeFromDictionary(String word) { words.remove(word); }

    @Override public synchronized void replaceAll(Collection<String> values) {
        var replacement = values == null ? Set.<String>of() : new LinkedHashSet<>(values);
        words.clear();
        addToDictionary(replacement);
    }

    @Override public synchronized void clear() { words.clear(); }
    @Override public boolean equals(Object other) { return other instanceof UserDictionary user && name.equals(user.name); }
    @Override public int hashCode() { return name.hashCode(); }
}
