package com.intellij.openapi.application;

import kotlin.jvm.functions.Function0;

public final class ReadResult<T> {
    public static final Companion Companion = new Companion();
    final T value;
    final Function0<T> write;

    ReadResult(T value, Function0<T> write) { this.value = value; this.write = write; }

    public static final class Companion {
        public <T> ReadResult<T> value(T value) { return new ReadResult<>(value, null); }
    }
}
