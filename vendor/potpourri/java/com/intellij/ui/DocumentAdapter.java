package com.intellij.ui;

import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

public abstract class DocumentAdapter implements DocumentListener {
    protected abstract void textChanged(DocumentEvent event);
    @Override public void insertUpdate(DocumentEvent event) { textChanged(event); }
    @Override public void removeUpdate(DocumentEvent event) { textChanged(event); }
    @Override public void changedUpdate(DocumentEvent event) { textChanged(event); }
}
