package com.intellij.ui.content.impl;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.ui.content.Content;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.JComponent;

public final class ContentImpl implements Content {
    private final ConcurrentHashMap<Key<?>, Object> data = new ConcurrentHashMap<>();
    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private String title;
    private String tabName;
    private JComponent component;
    private boolean closeable = true;
    private JComponent focus;
    private ActionGroup actions;
    private String place;
    private JComponent context;
    private Disposable disposer;
    private boolean disposeComponent = true;

    public ContentImpl(JComponent component, String title, boolean lockable) {
        this.component = component;
        this.title = title;
    }

    @SuppressWarnings("unchecked")
    public <T> T getUserData(Key<T> key) { return (T) data.get(key); }

    public <T> void putUserData(Key<T> key, T value) {
        if (value == null) data.remove(key);
        else data.put(key, value);
    }

    public JComponent getComponent() { return component; }
    public void setDisposer(Disposable disposer) { this.disposer = disposer; }
    @Override public void setShouldDisposeContent(boolean value) { disposeComponent = value; }

    public void setComponent(JComponent component) {
        var previous = this.component;
        this.component = component;
        changes.firePropertyChange("component", previous, component);
    }

    public String getDisplayName() { return title; }

    @Override public void setDisplayName(String name) {
        var previous = title;
        title = name;
        changes.firePropertyChange("displayName", previous, name);
    }

    @Override public String getTabName() { return tabName == null ? title : tabName; }

    @Override public void setTabName(String name) {
        var previous = getTabName();
        tabName = name;
        changes.firePropertyChange("tabName", previous, getTabName());
    }

    public boolean isCloseable() { return closeable; }

    public void setCloseable(boolean closeable) {
        boolean previous = this.closeable;
        this.closeable = closeable;
        changes.firePropertyChange("closeable", previous, closeable);
    }

    public JComponent getPreferredFocusableComponent() { return focus; }
    public void setPreferredFocusableComponent(JComponent component) { focus = component; }

    public void setActions(ActionGroup actions, String place, JComponent context) {
        this.actions = actions;
        this.place = place;
        this.context = context;
        changes.firePropertyChange("actions", null, actions);
    }

    public ActionGroup getActions() { return actions; }
    public String getPlace() { return place; }
    public JComponent getActionsContextComponent() { return context; }
    void addChangeListener(PropertyChangeListener listener) { changes.addPropertyChangeListener(listener); }
    void removeChangeListener(PropertyChangeListener listener) { changes.removePropertyChangeListener(listener); }

    boolean disposesComponent() { return disposeComponent; }

    public void dispose() {
        var cleanup = disposer;
        disposer = null;
        try {
            if (disposeComponent && component instanceof Disposable content) Disposer.dispose(content);
            if (cleanup != null) Disposer.dispose(cleanup);
        } finally {
            data.clear();
        }
    }
}
