package com.intellij.openapi.application;

import java.util.Objects;
import kotlin.jvm.functions.Function0;

public interface ReadResult<T> {
    Companion Companion = new Companion();

    static <T> ReadResult<T> value(T value) { return Companion.value(value); }

    static <T> ReadResult<T> writeAction(Function0<? extends T> action) {
        return Companion.writeAction(action);
    }

    final class Companion implements ReadAndWriteScope {
        private Companion() {}

        public <T> ReadResult<T> value(T value) { return new ReadValue<>(value); }

        @Override public <T> ReadResult<T> writeAction(Function0<? extends T> action) {
            return new PendingWrite<>(Objects.requireNonNull(action));
        }
    }
}

record ReadValue<T>(T value) implements ReadResult<T> {}
record PendingWrite<T>(Function0<? extends T> action) implements ReadResult<T> {}
