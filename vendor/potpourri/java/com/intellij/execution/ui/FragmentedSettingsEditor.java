package com.intellij.execution.ui;

import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SettingsEditor;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;

public abstract class FragmentedSettingsEditor<S extends FragmentedSettings> extends SettingsEditor<S> {
    protected final S mySettings;
    private Collection<SettingsEditorFragment<S, ?>> fragments;

    protected FragmentedSettingsEditor(S settings) { mySettings = settings; }
    protected abstract Collection<SettingsEditorFragment<S, ?>> createFragments();

    protected final Collection<SettingsEditorFragment<S, ?>> getFragments() {
        if (fragments == null) fragments = List.copyOf(createFragments());
        return fragments;
    }

    @Override protected JComponent createEditor() {
        var panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        for (var fragment : getFragments()) panel.add(fragment.getComponent());
        return panel;
    }

    @Override public void resetEditorFrom(S settings) {
        var visible = new HashMap<String, Boolean>();
        for (var option : settings.getSelectedOptions()) visible.put(option.getName(), option.getVisible());
        for (var fragment : getFragments()) {
            fragment.resetFrom(settings);
            fragment.setSelected(visible.getOrDefault(fragment.getId(), fragment.isInitiallyVisible(settings)));
        }
    }

    @Override public void applyEditorTo(S settings) throws ConfigurationException {
        var options = new java.util.LinkedHashMap<String, FragmentedSettings.Option>();
        for (var option : settings.getSelectedOptions()) options.put(option.getName(), option);
        for (var fragment : getFragments()) {
            fragment.applyTo(settings);
            options.put(fragment.getId(), new FragmentedSettings.Option(fragment.getId(), fragment.isSelected()));
        }
        settings.setSelectedOptions(List.copyOf(options.values()));
    }

    @Override protected void disposeEditor() {
        if (fragments != null) fragments.forEach(SettingsEditor::dispose);
    }
}
