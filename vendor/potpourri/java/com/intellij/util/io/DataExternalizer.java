package com.intellij.util.io;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

public interface DataExternalizer<T> {
    void save(DataOutput output, T value) throws IOException;
    T read(DataInput input) throws IOException;
}
