package com.intellij.openapi.options.newEditor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableGroup;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import java.awt.Component;
import java.util.List;
import kotlin.jvm.internal.DefaultConstructorMarker;

public class SettingsDialogFactory {
    public static final Companion Companion = new Companion(null);

    public static SettingsDialogFactory getInstance() { return Companion.getInstance(); }

    public DialogWrapper create(Project project, String key, Configurable page, boolean apply, boolean modal) {
        return new SettingsDialog(project, key, page, apply, modal);
    }
    public DialogWrapper create(Component parent, String key, Configurable page, boolean apply, boolean modal) {
        return new SettingsDialog(parent, key, page, apply, modal);
    }
    public DialogWrapper create(Project project, ConfigurableGroup[] groups, Configurable selected, String filter) {
        return create(project, List.of(groups), selected, filter);
    }
    public DialogWrapper create(Project project, List<? extends ConfigurableGroup> groups, Configurable selected, String filter) {
        return create(project, groups, selected, filter, true);
    }
    public DialogWrapper create(Project project, List<? extends ConfigurableGroup> groups, Configurable selected, String filter, boolean modal) {
        return new SettingsDialog(project, groups, selected, filter, modal);
    }

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public SettingsDialogFactory getInstance() { return ApplicationManager.getApplication().getService(SettingsDialogFactory.class); }
    }
}
