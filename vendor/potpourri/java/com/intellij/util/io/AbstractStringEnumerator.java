package com.intellij.util.io;

import com.intellij.openapi.Forceable;

import java.io.Closeable;

public interface AbstractStringEnumerator extends Closeable, Forceable, DataEnumerator<String> {
    void markCorrupted();
}
