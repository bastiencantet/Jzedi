package com.intellij.ui;

import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;

/** Lets a Swing listener override only the ancestor events it needs. */
public abstract class AncestorListenerAdapter implements AncestorListener {
    @Override public void ancestorAdded(AncestorEvent event) {}
    @Override public void ancestorRemoved(AncestorEvent event) {}
    @Override public void ancestorMoved(AncestorEvent event) {}
}
