package com.intellij.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.AbstractListModel;
import javax.swing.ComboBoxModel;

public class CollectionComboBoxModel<T> extends AbstractListModel<T> implements ComboBoxModel<T> {
    private final List<T> items;
    protected T mySelection;

    public CollectionComboBoxModel() { this(new ArrayList<>(), null); }
    public CollectionComboBoxModel(List<T> items) { this(items, items.isEmpty() ? null : items.get(0)); }

    public CollectionComboBoxModel(List<T> items, T selection) {
        this.items = items;
        mySelection = selection;
    }

    @Override public int getSize() { return items.size(); }
    @Override public T getElementAt(int index) { return items.get(index); }
    public List<T> getItems() { return Collections.unmodifiableList(items); }

    public void add(T item) {
        int index = items.size();
        items.add(item);
        fireIntervalAdded(this, index, index);
    }

    public void removeAll() {
        int size = items.size();
        if (size == 0) return;
        items.clear();
        fireIntervalRemoved(this, 0, size - 1);
    }

    @Override public Object getSelectedItem() { return mySelection; }
    public T getSelected() { return mySelection; }

    @Override public void setSelectedItem(Object item) {
        if (mySelection == item) return;
        @SuppressWarnings("unchecked") T value = (T)item;
        mySelection = value;
        update();
    }

    public void update() { fireContentsChanged(this, -1, -1); }
}
