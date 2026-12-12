package com.intellij.spellchecker.dictionary;

import com.intellij.util.Consumer;
import java.util.Objects;
import java.util.Set;

public interface Dictionary {
    default void consumeSuggestions(String word, Consumer<String> consumer) {
        Objects.requireNonNull(word);
        Objects.requireNonNull(consumer);
    }

    String getName();
    Boolean contains(String word);
    Set<String> getWords();

    default LookupStatus lookup(String word) {
        Boolean result = contains(Objects.requireNonNull(word));
        if (result == null) return LookupStatus.Alien;
        return result ? LookupStatus.Present : LookupStatus.Absent;
    }

    enum LookupStatus {
        Present, Absent, Alien;
        public boolean isNotPresent() { return this != Present; }
    }
}
