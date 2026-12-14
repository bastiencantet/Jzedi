package com.intellij.spellchecker.engine;

import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.spellchecker.dictionary.Dictionary;
import com.intellij.spellchecker.dictionary.EditableDictionary;
import com.intellij.spellchecker.dictionary.Loader;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public interface SpellCheckerEngine {
    static SpellCheckerEngine getInstance(Project project) {
        Objects.requireNonNull(project, "project");
        var caller = potpourri.WindowPool.pluginCallerLoader();
        var owner = potpourri.WindowPool.windowOwnerOf(caller);
        if (project.isDisposed() || (owner != null && potpourri.WindowPool.windowProjectOf(owner) != project))
            throw new ProcessCanceledException();
        return project.getService(SpellCheckerEngine.class);
    }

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
