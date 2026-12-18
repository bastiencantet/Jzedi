package com.intellij.openapi.application;

import kotlin.jvm.functions.Function0;

public interface ReadAndWriteScope {
    <T> ReadResult<T> writeAction(Function0<? extends T> action);
}
