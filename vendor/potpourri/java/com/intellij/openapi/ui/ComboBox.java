package com.intellij.openapi.ui;

import javax.swing.ComboBoxModel;
import javax.swing.JComboBox;

public class ComboBox<E> extends JComboBox<E> {
    public ComboBox() {}
    public ComboBox(E[] items) { super(items); }
    public ComboBox(ComboBoxModel<E> model) { super(model); }
    public ComboBox(int width) { setWidth(width); }
    public ComboBox(E[] items, int width) { super(items); setWidth(width); }
    public ComboBox(ComboBoxModel<E> model, int width) { super(model); setWidth(width); }
    private void setWidth(int width) {
        if (width > 0) setPreferredSize(new java.awt.Dimension(width, getPreferredSize().height));
    }
}
