package com.intellij.openapi.editor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.EditorCustomization;
import java.util.Set;

public class SpellCheckingEditorCustomizationProvider {
    public static SpellCheckingEditorCustomizationProvider getInstance() {
        return ApplicationManager.getApplication().getService(SpellCheckingEditorCustomizationProvider.class);
    }

    public final EditorCustomization getCustomization(boolean enabled) {
        return enabled ? getEnabledCustomization() : getDisabledCustomization();
    }

    // The base provider has no spell-checking tools to enable or suppress.
    public EditorCustomization getEnabledCustomization() { return null; }
    public EditorCustomization getDisabledCustomization() { return null; }
    public Set<String> getSpellCheckingToolNames() { return Set.of(); }
}
