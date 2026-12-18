package com.intellij.ide.actions;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableGroup;
import com.intellij.openapi.options.ConfigurableWithId;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.options.newEditor.SettingsDialogFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.sequences.Sequence;

public class ShowSettingsUtilImpl extends ShowSettingsUtil {
    public static final Companion Companion = new Companion(null);

    public static DialogWrapper getDialog(Project project, List<? extends ConfigurableGroup> groups, Configurable selected) {
        return Companion.getDialog(project, groups, selected);
    }
    public static void showSettings(Project project, List<? extends ConfigurableGroup> groups, Configurable selected) {
        Companion.showSettings(project, groups, selected);
    }
    public static ConfigurableGroup[] getConfigurableGroups(Project project, boolean withIdeSettings) {
        return Companion.getConfigurableGroups(project, withIdeSettings);
    }
    public static List<Configurable> getConfigurables(Project project, boolean applicationPages, boolean projectPages) {
        return Companion.getConfigurables(project, applicationPages, projectPages);
    }
    public static void showSettingsDialog(Project project, String name, String filter) { Companion.showSettingsDialog(project, name, filter); }
    public static String createDimensionKey(Configurable page) { return Companion.createDimensionKey(page); }

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public DialogWrapper getDialog(Project project, List<? extends ConfigurableGroup> groups, Configurable selected) {
            return SettingsDialogFactory.getInstance().create(project, groups, selected, null);
        }
        public void showSettings(Project project, List<? extends ConfigurableGroup> groups, Configurable selected) {
            ((ShowSettingsUtilImpl)ShowSettingsUtil.getInstance()).openGroups(project, groups, selected, null);
        }
        public ConfigurableGroup[] getConfigurableGroups(Project project, boolean withIdeSettings) {
            var groups = new ArrayList<ConfigurableGroup>();
            var projectPages = declaredPages(project, false, true);
            if (!projectPages.isEmpty()) groups.add(group(project.getName(), projectPages));
            var applicationPages = declaredPages(project, withIdeSettings, false);
            if (!applicationPages.isEmpty()) groups.add(group(getSettingsMenuName(), applicationPages));
            return groups.toArray(ConfigurableGroup[]::new);
        }
        public List<Configurable> getConfigurables(Project project, boolean applicationPages, boolean projectPages) {
            return declaredPages(project, applicationPages, projectPages);
        }
        public Sequence<Configurable> configurables(Project project, boolean applicationPages, boolean projectPages) {
            return () -> getConfigurables(project, applicationPages, projectPages).iterator();
        }
        public void showSettingsDialog(Project project, String name, String filter) {
            var instance = (ShowSettingsUtilImpl)ShowSettingsUtil.getInstance();
            var page = findByName(project, name);
            instance.editConfigurable(project, page, configured -> {
                if (filter == null) return;
                if (configured instanceof SearchableConfigurable searchable) {
                    var reveal = searchable.enableSearch(filter);
                    if (reveal != null) reveal.run();
                } else configured.focusOn(filter);
            });
        }
        public String createDimensionKey(Configurable page) {
            Objects.requireNonNull(page);
            var name = page instanceof ConfigurableWithId identified ? identified.getId() : page.getDisplayName();
            return "Settings." + Objects.requireNonNullElse(name, page.getClass().getName()).replaceAll("[^A-Za-z0-9._-]", "_");
        }
    }
}
