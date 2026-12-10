package com.intellij.util.containers;

import java.util.AbstractList;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;

public final class FList<E> extends AbstractList<E> {
    private static final FList<?> EMPTY = new FList<>(null, null, 0);
    private final E head;
    private final FList<E> tail;
    private final int size;

    private FList(E head, FList<E> tail, int size) {
        this.head = head;
        this.tail = tail;
        this.size = size;
    }

    @SuppressWarnings("unchecked")
    public static <E> FList<E> emptyList() { return (FList<E>) EMPTY; }
    public static <E> FList<E> singleton(E item) { return FList.<E>emptyList().prepend(item); }

    public FList<E> prepend(E item) { return new FList<>(item, this, size + 1); }
    public E getHead() { return head; }
    public FList<E> getTail() { return tail; }
    @Override public int size() { return size; }

    @Override public E get(int index) {
        Objects.checkIndex(index, size);
        var node = this;
        while (index-- > 0) node = node.tail;
        return node.head;
    }

    @Override public Iterator<E> iterator() {
        return new Iterator<>() {
            private FList<E> node = FList.this;
            @Override public boolean hasNext() { return !node.isEmpty(); }
            @Override public E next() {
                if (!hasNext()) throw new NoSuchElementException();
                E item = node.head;
                node = node.tail;
                return item;
            }
        };
    }
}
