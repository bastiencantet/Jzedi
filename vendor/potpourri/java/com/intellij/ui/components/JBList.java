package com.intellij.ui.components;

import java.util.Arrays;
import java.util.Collection;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.ListModel;

public class JBList<E> extends JList<E> {
    public JBList() {
        super();
    }

    public JBList(ListModel<E> model) {
        super(model);
    }

    @SafeVarargs
    public JBList(E... items) {
        this(createDefaultListModel(items));
    }

    public JBList(Collection<? extends E> items) {
        this(createDefaultListModel(items));
    }

    @SafeVarargs
    public static <T> DefaultListModel<T> createDefaultListModel(T... items) {
        return createDefaultListModel(Arrays.asList(items));
    }

    public static <T> DefaultListModel<T> createDefaultListModel(Iterable<? extends T> items) {
        var model = new DefaultListModel<T>();
        for (T item : items) model.addElement(item);
        return model;
    }

    public boolean isEmpty() {
        return getItemsCount() == 0;
    }

    public int getItemsCount() {
        return getModel().getSize();
    }
}
