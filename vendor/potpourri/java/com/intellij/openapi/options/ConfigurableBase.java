package com.intellij.openapi.options;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.util.Objects;
import javax.swing.JComponent;

public abstract class ConfigurableBase<UI extends ConfigurableUi<S>, S>
        implements SearchableConfigurable, Configurable.NoScroll {
    private final String id;
    private final String displayName;
    private final String helpTopic;
    private UI ui;

    protected ConfigurableBase(String id, String displayName, String helpTopic) {
        this.id = Objects.requireNonNull(id);
        this.displayName = Objects.requireNonNull(displayName);
        this.helpTopic = helpTopic;
    }

    @Override public final String getId() { return id; }
    @Override public final String getDisplayName() { return displayName; }
    @Override public final String getHelpTopic() { return helpTopic; }
    protected abstract S getSettings();
    protected abstract UI createUi();

    @Override public final JComponent createComponent() {
        if (ui == null) ui = Objects.requireNonNull(createUi());
        return Objects.requireNonNull(ui.getComponent());
    }

    @Override public void reset() { if (ui != null) ui.reset(getSettings()); }
    @Override public final boolean isModified() { return ui != null && ui.isModified(getSettings()); }
    @Override public final void apply() throws ConfigurationException { if (ui != null) ui.apply(getSettings()); }
    @Override public Runnable enableSearch(String option) { return ui == null ? null : ui.enableSearch(option); }
    @Override public JComponent getPreferredFocusedComponent() {
        return ui == null ? null : ui.getPreferredFocusedComponent();
    }

    @Override public void disposeUIResources() {
        UI current = ui;
        ui = null;
        if (current instanceof Disposable disposable) Disposer.dispose(disposable);
    }
}
