package com.intellij.spellchecker;

import com.intellij.openapi.project.Project;
import com.intellij.spellchecker.dictionary.EditableDictionary;
import com.intellij.spellchecker.state.AppDictionaryState;
import com.intellij.spellchecker.state.ProjectDictionaryState;
import com.intellij.spellchecker.util.SpellCheckerBundle;
import java.util.List;
import java.util.Objects;

public final class PlatformSettingsDictionaryLayersProvider implements DictionaryLayersProvider {
    @Override public List<DictionaryLayer> getLayers(Project project) {
        return List.of(ApplicationLayer.INSTANCE, new ProjectLayer(Objects.requireNonNull(project, "project")));
    }

    private enum ApplicationLayer implements DictionaryLayer {
        INSTANCE;

        @Override public String getName() { return SpellCheckerBundle.message("dictionary.name.application.level"); }
        @Override public EditableDictionary getDictionary() { return AppDictionaryState.getInstance().getDictionary(); }
    }

    private record ProjectLayer(Project project) implements DictionaryLayer {
        @Override public String getName() { return SpellCheckerBundle.message("dictionary.name.project.level"); }

        @Override public EditableDictionary getDictionary() {
            return project.getService(ProjectDictionaryState.class).getProjectDictionary();
        }
    }
}
