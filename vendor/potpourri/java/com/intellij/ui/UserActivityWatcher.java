package com.intellij.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.ItemListener;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import javax.swing.*;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;

public final class UserActivityWatcher {
    private final IdentityHashMap<Component, List<Runnable>> bindings = new IdentityHashMap<>();
    private final List<UserActivityListener> listeners = new ArrayList<>();

    public void addUserActivityListener(UserActivityListener listener, Disposable parent) {
        listeners.add(listener);
        Disposable remove = () -> {
            listeners.remove(listener);
            if (listeners.isEmpty()) for (var component : List.copyOf(bindings.keySet())) unregister(component);
        };
        if (!Disposer.tryRegister(parent, remove)) remove.dispose();
    }

    private void changed() {
        for (var listener : List.copyOf(listeners)) listener.stateChanged();
    }

    public void register(Component component) {
        if (bindings.containsKey(component)) return;
        var cleanups = new ArrayList<Runnable>();
        bindings.put(component, cleanups);
        ItemListener itemListener = event -> changed();
        if (component instanceof JTextComponent text) {
            var listener = new DocumentListener() {
                public void insertUpdate(DocumentEvent event) { changed(); }
                public void removeUpdate(DocumentEvent event) { changed(); }
                public void changedUpdate(DocumentEvent event) { changed(); }
            };
            java.beans.PropertyChangeListener swap = event -> {
                if (event.getOldValue() instanceof Document old) old.removeDocumentListener(listener);
                if (event.getNewValue() instanceof Document next) next.addDocumentListener(listener);
                changed();
            };
            text.getDocument().addDocumentListener(listener);
            text.addPropertyChangeListener("document", swap);
            cleanups.add(() -> {
                text.removePropertyChangeListener("document", swap);
                text.getDocument().removeDocumentListener(listener);
            });
        } else if (component instanceof AbstractButton button) {
            button.addItemListener(itemListener);
            cleanups.add(() -> button.removeItemListener(itemListener));
        } else if (component instanceof JComboBox<?> combo) {
            combo.addItemListener(itemListener);
            cleanups.add(() -> combo.removeItemListener(itemListener));
        } else if (component instanceof JSpinner spinner) {
            ChangeListener listener = event -> changed();
            spinner.addChangeListener(listener);
            cleanups.add(() -> spinner.removeChangeListener(listener));
        }
        if (component instanceof Container container) {
            var listener = new ContainerAdapter() {
                @Override public void componentAdded(ContainerEvent event) { register(event.getChild()); }
                @Override public void componentRemoved(ContainerEvent event) { unregister(event.getChild()); }
            };
            container.addContainerListener(listener);
            cleanups.add(() -> container.removeContainerListener(listener));
            for (var child : container.getComponents()) register(child);
        }
    }

    public void unregister(Component component) {
        var cleanups = bindings.remove(component);
        if (cleanups == null) return;
        for (var cleanup : cleanups) cleanup.run();
        if (component instanceof Container container)
            for (var child : container.getComponents()) unregister(child);
    }
}
