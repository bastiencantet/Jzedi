package com.intellij.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;

public class SmartList<E> extends ArrayList<E> {
    public SmartList() {}
    public SmartList(E value) { super(1); add(value); }
    public SmartList(Collection<? extends E> values) { super(values); }
    @SafeVarargs public SmartList(E... values) { super(Arrays.asList(values)); }
    public int getModificationCount() { return modCount; }
}
