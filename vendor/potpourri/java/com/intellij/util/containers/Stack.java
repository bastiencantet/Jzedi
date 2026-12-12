package com.intellij.util.containers;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EmptyStackException;

public class Stack<T> extends ArrayList<T> {
    public Stack() {}
    public Stack(int capacity) { super(capacity); }
    public Stack(Collection<? extends T> elements) { super(elements); }

    @SafeVarargs public Stack(T... elements) {
        super(elements.length);
        for (T element : elements) push(element);
    }

    private int top() {
        if (isEmpty()) throw new EmptyStackException();
        return size() - 1;
    }

    public void push(T element) { add(element); }
    public T peek() { return get(top()); }
    public T pop() { return remove(top()); }
    public T tryPop() { return isEmpty() ? null : pop(); }
    public boolean empty() { return isEmpty(); }

    public int search(Object element) {
        int index = lastIndexOf(element);
        return index == -1 ? -1 : size() - index;
    }
}
