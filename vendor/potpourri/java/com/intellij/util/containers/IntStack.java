package com.intellij.util.containers;

import java.util.Arrays;
import java.util.EmptyStackException;

/** A mutable LIFO stack whose entries are unboxed integer values. */
public class IntStack implements Cloneable {
    private int[] data;
    private int size;

    public IntStack() {
        this(5);
    }

    public IntStack(int capacity) {
        data = new int[capacity];
    }

    public void push(int value) {
        if (size == data.length) {
            int capacity = Math.max(size + 1, size + size / 2);
            data = Arrays.copyOf(data, capacity);
        }
        data[size++] = value;
    }

    public int peek() {
        if (size == 0) throw new EmptyStackException();
        return data[size - 1];
    }

    public int pop() {
        if (size == 0) throw new EmptyStackException();
        return data[--size];
    }

    public int get(int index) {
        if (index < 0 || index >= size) throw new IndexOutOfBoundsException(index);
        return data[index];
    }

    public int size() { return size; }
    public boolean empty() { return size == 0; }
    public void clear() { size = 0; }

    @Override public IntStack clone() {
        try {
            var copy = (IntStack) super.clone();
            copy.data = data.clone();
            return copy;
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @Override public boolean equals(Object other) {
        return other instanceof IntStack stack && size == stack.size
                && Arrays.equals(data, 0, size, stack.data, 0, stack.size);
    }

    @Override public int hashCode() {
        int result = 1;
        for (int i = 0; i < size; i++) result = 31 * result + data[i];
        return result;
    }

    @Override public String toString() {
        return Arrays.toString(Arrays.copyOf(data, size));
    }
}
