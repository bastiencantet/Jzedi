package com.intellij.openapi.options;

import com.intellij.openapi.Disposable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;

public abstract class SettingsEditor<T> implements Disposable {
    private final List<SettingsEditorListener<T>> listeners = new ArrayList<>();
    private JComponent component;
    private boolean resetting;
    private boolean disposed;

    protected abstract JComponent createEditor();
    protected abstract void resetEditorFrom(T settings);
    protected abstract void applyEditorTo(T settings) throws ConfigurationException;
    protected void disposeEditor() {}

    public final JComponent getComponent() {
        if (disposed) throw new IllegalStateException("Settings editor is disposed");
        if (component == null) component = Objects.requireNonNull(createEditor());
        return component;
    }

    public final void resetFrom(T settings) {
        getComponent();
        resetting = true;
        try { resetEditorFrom(settings); }
        finally { resetting = false; }
    }

    public final void applyTo(T settings) throws ConfigurationException {
        getComponent();
        applyEditorTo(settings);
    }

    public final void addSettingsEditorListener(SettingsEditorListener<T> listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    public final void removeSettingsEditorListener(SettingsEditorListener<T> listener) { listeners.remove(listener); }

    protected final void fireEditorStateChanged() {
        if (!resetting) for (var listener : List.copyOf(listeners)) listener.stateChanged(this);
    }

    @Override public final void dispose() {
        if (disposed) return;
        disposed = true;
        try { disposeEditor(); }
        finally {
            listeners.clear();
            component = null;
        }
    }
}
