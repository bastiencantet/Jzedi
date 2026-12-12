package com.intellij.util.io;

import java.io.IOException;

public interface DataEnumerator<T> {
    int NULL_ID = 0;
    int enumerate(T value) throws IOException;
    T valueOf(int id) throws IOException;
}
