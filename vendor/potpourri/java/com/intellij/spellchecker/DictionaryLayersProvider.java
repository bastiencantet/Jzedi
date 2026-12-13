package com.intellij.spellchecker;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

public interface DictionaryLayersProvider {
    Companion Companion = new Companion();

    List<DictionaryLayer> getLayers(Project project);

    static Collection<DictionaryLayer> getAllLayers(Project project) { return Companion.getAllLayers(project); }

    static DictionaryLayer getLayer(Project project, String layerName) {
        return Companion.getLayer(project, layerName);
    }

    final class Companion {
        private static final ExtensionPointName<DictionaryLayersProvider> EP_NAME =
                new ExtensionPointName<>("com.intellij.spellchecker.dictionaryLayersProvider");

        private Companion() {}

        public ExtensionPointName<DictionaryLayersProvider> getEP_NAME() { return EP_NAME; }

        public Collection<DictionaryLayer> getAllLayers(Project project) {
            Objects.requireNonNull(project, "project");
            List<DictionaryLayer> result = new ArrayList<>();
            for (var provider : EP_NAME.getExtensionList()) result.addAll(provider.getLayers(project));
            return result;
        }

        public DictionaryLayer getLayer(Project project, String layerName) {
            Objects.requireNonNull(layerName, "layerName");
            return getAllLayers(project).stream().filter(layer -> layer.getName().equals(layerName))
                    .findFirst().orElse(null);
        }
    }
}
