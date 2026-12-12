package com.intellij.spellchecker.state;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.ProjectPreferenceStore;
import com.intellij.openapi.project.Project;
import com.intellij.spellchecker.dictionary.EditableDictionary;
import com.intellij.spellchecker.dictionary.ProjectDictionary;
import com.intellij.spellchecker.dictionary.UserDictionary;
import com.intellij.util.EventDispatcher;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import org.jdom.Element;

public final class ProjectDictionaryState implements PersistentStateComponent<ProjectDictionaryState> {
    private static final String STATE_NAME = "ProjectDictionaryState";
    private static final int MAX_DICTIONARIES = 128;
    private static final int MAX_WORDS = 8192;
    public List<DictionaryState> dictionaryStates = new ArrayList<>();
    private final ProjectDictionary dictionary = new ProjectDictionary();
    private final EventDispatcher<DictionaryStateListener> listeners = EventDispatcher.create(DictionaryStateListener.class);

    public ProjectDictionaryState() {
        dictionary.setActiveName(ProjectDictionary.DEFAULT_CURRENT_DICT_NAME);
    }

    public ProjectDictionaryState(Project project) {
        this();
        project.getService(ProjectPreferenceStore.class).register(STATE_NAME, new Preferences());
    }

    public ProjectDictionary getProjectDictionary() { return dictionary; }

    public void setProjectDictionary(ProjectDictionary value) {
        dictionary.replaceDictionaries(value.getDictionaries());
        listeners.getMulticaster().dictChanged(dictionary);
    }

    public void addProjectDictListener(DictionaryStateListener listener) { listeners.addListener(listener); }

    @Override public ProjectDictionaryState getState() {
        var state = new ProjectDictionaryState();
        dictionary.getDictionaries().stream().sorted(Comparator.comparing(EditableDictionary::getName))
                .map(item -> new DictionaryState(item).getState()).forEach(state.dictionaryStates::add);
        return state;
    }

    @Override public void loadState(ProjectDictionaryState state) {
        var names = new LinkedHashSet<String>();
        var loaded = new LinkedHashSet<EditableDictionary>();
        int total = 0;
        if (state.dictionaryStates.size() > MAX_DICTIONARIES)
            throw new IllegalArgumentException("Too many user dictionaries");
        for (DictionaryState item : state.dictionaryStates) {
            String name = checkedTerm(item.name);
            if (!names.add(name)) throw new IllegalArgumentException("Duplicate user dictionary");
            var words = Objects.requireNonNull(item.words);
            if (words.size() > MAX_WORDS - total) throw new IllegalArgumentException("Too many user dictionary words");
            total += words.size();
            words.forEach(ProjectDictionaryState::checkedTerm);
            loaded.add(new UserDictionary(name, words));
        }
        dictionary.replaceDictionaries(loaded);
        listeners.getMulticaster().dictChanged(dictionary);
    }

    private static String checkedTerm(String term) {
        Objects.requireNonNull(term);
        if (term.isBlank() || term.length() > 256 || term.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid user dictionary term");
        return term;
    }

    private final class Preferences implements PersistentStateComponent<Element> {
        @Override public Element getState() {
            var state = new Element(STATE_NAME);
            int total = 0;
            var dictionaries = ProjectDictionaryState.this.getState().dictionaryStates;
            if (dictionaries.size() > MAX_DICTIONARIES) throw new IllegalArgumentException("Too many user dictionaries");
            for (var item : dictionaries) {
                if (item.words.isEmpty()) continue;
                if (item.words.size() > MAX_WORDS - total) throw new IllegalArgumentException("Too many user dictionary words");
                total += item.words.size();
                var child = new Element("dictionary").setAttribute("name", checkedTerm(item.name));
                item.words.stream().sorted().forEach(word ->
                        child.addContent(new Element("word").setAttribute("value", checkedTerm(word))));
                state.addContent(child);
            }
            return total == 0 ? null : state;
        }

        @Override public void loadState(Element element) {
            if (!STATE_NAME.equals(element.getName())) throw new IllegalArgumentException("Unexpected dictionary state root");
            var state = new ProjectDictionaryState();
            int total = 0;
            if (element.getChildren().size() > MAX_DICTIONARIES) throw new IllegalArgumentException("Too many user dictionaries");
            for (Element child : element.getChildren()) {
                if (!"dictionary".equals(child.getName())) throw new IllegalArgumentException("Unexpected dictionary state entry");
                if (child.getChildren().size() > MAX_WORDS - total) throw new IllegalArgumentException("Too many user dictionary words");
                total += child.getChildren().size();
                var item = new DictionaryState();
                item.name = child.getAttributeValue("name");
                item.words = new LinkedHashSet<>();
                for (Element word : child.getChildren()) {
                    if (!"word".equals(word.getName()) || !item.words.add(checkedTerm(word.getAttributeValue("value"))))
                        throw new IllegalArgumentException("Invalid dictionary word entry");
                }
                state.dictionaryStates.add(item);
            }
            ProjectDictionaryState.this.loadState(state);
        }
    }
}
