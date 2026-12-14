package com.intellij.spellchecker.settings;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.ProjectPreferenceStore;
import com.intellij.openapi.project.Project;
import com.intellij.spellchecker.util.SpellCheckerBundle;
import com.intellij.util.PathUtil;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jdom.Element;

public final class SpellCheckerSettings implements PersistentStateComponent<Element> {
    private static final String STATE_NAME = "SpellCheckerSettings";
    private static final String DEFAULT_DICTIONARY = SpellCheckerBundle.message("dictionary.name.project.level");
    private static final int MAX_ENTRIES = 4096;
    private List<String> oldFolders = new ArrayList<>();
    private List<String> customPaths = List.of();
    private Set<String> disabledDictionaries = new LinkedHashSet<>();
    private String dictionaryToSave = DEFAULT_DICTIONARY;
    private boolean useSingleDictionary;
    private boolean transferred;

    public SpellCheckerSettings() {}

    public SpellCheckerSettings(Project project) {
        project.getService(ProjectPreferenceStore.class).register(STATE_NAME, this);
    }

    public static SpellCheckerSettings getInstance(Project project) {
        return project.getService(SpellCheckerSettings.class);
    }

    public String getDictionaryToSave() { return dictionaryToSave; }
    public void setDictionaryToSave(String dictionary) { dictionaryToSave = Objects.requireNonNull(dictionary); }
    public boolean isUseSingleDictionaryToSave() { return useSingleDictionary; }
    public void setUseSingleDictionaryToSave(boolean value) { useSingleDictionary = value; }
    public boolean isSettingsTransferred() { return transferred; }
    public void setSettingsTransferred(boolean value) { transferred = value; }

    public List<String> getCustomDictionariesPaths() { return customPaths; }
    public void setCustomDictionariesPaths(List<String> paths) {
        Objects.requireNonNull(paths);
        if (paths.size() > MAX_ENTRIES) throw new IllegalArgumentException("Too many custom dictionary paths");
        customPaths = List.copyOf(paths);
        oldFolders = List.of();
    }
    public Set<String> getRuntimeDisabledDictionariesNames() { return disabledDictionaries; }
    public void setRuntimeDisabledDictionariesNames(Set<String> names) {
        disabledDictionaries = new LinkedHashSet<>(Objects.requireNonNull(names));
    }

    @Override public Element getState() {
        if (customPaths.isEmpty() && oldFolders.isEmpty() && disabledDictionaries.isEmpty()
                && dictionaryToSave.equals(DEFAULT_DICTIONARY) && !useSingleDictionary && !transferred) return null;
        var state = new Element(STATE_NAME);
        writeEntries(state, "RuntimeDictionaries", "RuntimeDictionary", disabledDictionaries);
        if (oldFolders.isEmpty() || !customPaths.isEmpty()) {
            writeEntries(state, "Folders", "Folder", customPaths.stream().map(SpellCheckerSettings::parent).toList());
            writeEntries(state, "CustomDictionaries", "CustomDictionary", customPaths);
        } else {
            writeEntries(state, "Folders", "Folder", oldFolders);
        }
        return state.setAttribute("DefaultDictionary", dictionaryToSave)
                .setAttribute("UseSingleDictionary", Boolean.toString(useSingleDictionary))
                .setAttribute("transferred", Boolean.toString(transferred));
    }

    @Override public void loadState(Element state) {
        if (!STATE_NAME.equals(state.getName())) throw new IllegalArgumentException("Unexpected spelling settings root");
        var disabled = readEntries(state, "RuntimeDictionaries", "RuntimeDictionary");
        var paths = readEntries(state, "CustomDictionaries", "CustomDictionary");
        var folders = state.getAttributeValue("CustomDictionaries") == null
                ? readEntries(state, "Folders", "Folder") : new ArrayList<String>();
        disabledDictionaries = new LinkedHashSet<>(disabled);
        customPaths = List.copyOf(paths);
        oldFolders = folders;
        dictionaryToSave = state.getAttributeValue("DefaultDictionary", DEFAULT_DICTIONARY);
        useSingleDictionary = Boolean.parseBoolean(state.getAttributeValue("UseSingleDictionary"));
        transferred = Boolean.parseBoolean(state.getAttributeValue("transferred"));
    }

    private static List<String> readEntries(Element state, String countKey, String prefix) {
        int count;
        try {
            count = Integer.parseInt(state.getAttributeValue(countKey, "0"));
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("Invalid dictionary entry count", failure);
        }
        if (count < 0 || count > MAX_ENTRIES) throw new IllegalArgumentException("Invalid dictionary entry count");
        var result = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) {
            var value = state.getAttributeValue(prefix + i);
            if (value != null) result.add(value);
        }
        return result;
    }

    private static void writeEntries(Element state, String countKey, String prefix, Collection<String> values) {
        if (values.size() > MAX_ENTRIES) throw new IllegalArgumentException("Too many dictionary entries");
        state.setAttribute(countKey, Integer.toString(values.size()));
        int index = 0;
        for (var value : values) state.setAttribute(prefix + index++, Objects.requireNonNull(value));
    }

    private static String parent(String path) {
        var normalized = PathUtil.toSystemIndependentName(path);
        int separator = normalized.lastIndexOf('/');
        return separator < 0 ? "" : normalized.substring(0, Math.max(separator, 1));
    }
}
