package com.intellij.spellchecker.dictionary;

import java.util.function.Consumer;

public interface Loader {
    void load(Consumer<String> consumer);
    String getName();
}
