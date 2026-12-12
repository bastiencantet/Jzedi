package com.intellij.openapi.options;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.ui.DialogPanel;
import com.intellij.openapi.util.Disposer;
import javax.swing.JComponent;

public abstract class DslConfigurableBase implements UnnamedConfigurable {
    private Disposable disposable;
    private DialogPanel panel;

    protected final Disposable getDisposable() { return disposable; }
    public abstract DialogPanel createPanel();

    @Override public final JComponent createComponent() {
        if (panel != null) return panel;
        disposable = Disposer.newDisposable("Settings panel");
        try {
            panel = java.util.Objects.requireNonNull(createPanel());
            return panel;
        } catch (RuntimeException | LinkageError failure) {
            disposeUIResources();
            throw failure;
        }
    }

    @Override public boolean isModified() { return panel != null && panel.isModified(); }
    @Override public void reset() { if (panel != null) panel.reset(); }
    @Override public void apply() throws ConfigurationException {
        if (panel == null) return;
        try {
            panel.apply();
        } catch (DialogPanel.InvalidInput failure) {
            throw new ConfigurationException(failure.getMessage(), failure, ConfigurationException.getDefaultTitle());
        }
    }

    @Override public void disposeUIResources() {
        panel = null;
        var scope = disposable;
        disposable = null;
        if (scope != null) Disposer.dispose(scope);
    }
}
