package com.intellij.ui;

import com.intellij.util.ui.EditableModel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import javax.swing.AbstractListModel;

public class CollectionListModel<T> extends AbstractListModel<T> implements EditableModel {
    private final List<T> items;

    public CollectionListModel(Collection<? extends T> items) { this(new ArrayList<>(items), true); }
    public CollectionListModel(List<T> items, boolean useBackingList) { this.items = Objects.requireNonNull(items); }
    public CollectionListModel(List<? extends T> items) { this((Collection<? extends T>)items); }
    @SafeVarargs public CollectionListModel(T... items) { this(Arrays.asList(items)); }

    protected final List<T> getInternalList() { return items; }
    @Override public int getSize() { return items.size(); }
    @Override public T getElementAt(int index) { return items.get(index); }
    public List<T> getItems() { return Collections.unmodifiableList(items); }
    public List<T> toList() { return new ArrayList<>(items); }
    public int getElementIndex(T item) { return items.indexOf(item); }
    public boolean isEmpty() { return items.isEmpty(); }
    public boolean contains(T item) { return items.contains(item); }

    public void add(T item) { add(getSize(), item); }
    public void add(int index, T item) {
        items.add(index, item);
        fireIntervalAdded(this, index, index);
    }
    public void add(List<? extends T> values) { addAll(getSize(), values); }
    public void addAll(int index, List<? extends T> values) {
        int added = values.size();
        if (items.addAll(index, values)) fireIntervalAdded(this, index, index + added - 1);
    }

    public void remove(T item) {
        int index = items.indexOf(item);
        if (index >= 0) remove(index);
    }
    public void remove(int index) { removeRange(index, index); }
    public void removeAll() {
        if (!items.isEmpty()) removeRange(0, getSize() - 1);
    }

    public void removeRange(int from, int to) {
        if (from > to) throw new IllegalArgumentException("Invalid range");
        Objects.checkFromToIndex(from, to + 1, items.size());
        for (int index = to; index >= from; index--) itemReplaced(items.remove(index), null);
        fireIntervalRemoved(this, from, to);
    }

    public void setElementAt(T item, int index) {
        itemReplaced(items.set(index, item), item);
        fireContentsChanged(this, index, index);
    }
    protected void itemReplaced(T oldItem, T newItem) {}
    public void contentsChanged(T item) {
        int index = items.indexOf(item);
        if (index >= 0) fireContentsChanged(this, index, index);
    }
    public void allContentsChanged() {
        if (!items.isEmpty()) fireContentsChanged(this, 0, items.size() - 1);
    }
    public void sort(Comparator<? super T> comparator) {
        items.sort(comparator);
        allContentsChanged();
    }
    public void replaceAll(List<? extends T> values) {
        var copy = new ArrayList<>(values);
        removeAll();
        add(copy);
    }

    @Override public void addRow() {}
    @Override public void removeRow(int index) { remove(index); }
    @Override public void exchangeRows(int first, int second) {
        Collections.swap(items, first, second);
        fireContentsChanged(this, Math.min(first, second), Math.max(first, second));
    }
    @Override public boolean canExchangeRows(int first, int second) { return true; }
}
