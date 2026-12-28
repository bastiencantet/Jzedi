package com.intellij.openapi.ui;

import java.awt.Dimension;
import java.util.Objects;
import javax.swing.ComboBoxModel;
import javax.swing.JComboBox;

public class ComboBox<E> extends JComboBox<E> {
    private boolean restoringEditor;
    private int minimumAndPreferredWidth = -1;

    public ComboBox() {}
    public ComboBox(E[] items) { super(items); }
    public ComboBox(ComboBoxModel<E> model) { super(model); }
    public ComboBox(int width) { setWidth(width); }
    public ComboBox(E[] items, int width) { super(items); setWidth(width); }
    public ComboBox(ComboBoxModel<E> model, int width) { super(model); setWidth(width); }
    @SuppressWarnings("unchecked")
    public E getItem() { return (E)getSelectedItem(); }
    public void setItem(E item) { setSelectedItem(item); }

    @Override public void setSelectedItem(Object item) {
        // Hosted text edits can leave the editor dirty without a Swing focus
        // transfer. Swing skips the model update when Reset reselects its value.
        var editor = getEditor();
        if (!restoringEditor && isEditable() && editor != null) {
            var selected = getSelectedItem();
            if (Objects.equals(selected, item) && !Objects.equals(selected, editor.getItem())) {
                restoringEditor = true;
                try {
                    configureEditor(editor, selected);
                } finally {
                    restoringEditor = false;
                }
            }
        }
        super.setSelectedItem(item);
    }

    public void setMinimumAndPreferredWidth(int width) {
        minimumAndPreferredWidth = width;
        revalidate();
    }

    @Override public Dimension getPreferredSize() {
        var size = super.getPreferredSize();
        return minimumAndPreferredWidth < 0 ? size : new Dimension(minimumAndPreferredWidth, size.height);
    }

    @Override public Dimension getMinimumSize() {
        var size = super.getMinimumSize();
        return minimumAndPreferredWidth < 0 ? size : new Dimension(minimumAndPreferredWidth, size.height);
    }

    private void setWidth(int width) {
        if (width > 0) setPreferredSize(new Dimension(width, getPreferredSize().height));
    }
}
