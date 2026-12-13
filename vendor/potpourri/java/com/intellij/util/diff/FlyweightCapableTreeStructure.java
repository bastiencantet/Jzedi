package com.intellij.util.diff;

import com.intellij.openapi.util.Ref;

public interface FlyweightCapableTreeStructure<T> {
    T getRoot();
    T getParent(T node);
    int getChildren(T node, Ref<T[]> into);
    void disposeChildren(T[] nodes, int count);
    CharSequence toString(T node);
    int getStartOffset(T node);
    int getEndOffset(T node);
}
