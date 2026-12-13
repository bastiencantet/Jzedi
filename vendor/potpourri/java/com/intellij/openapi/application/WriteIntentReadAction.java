package com.intellij.openapi.application;

import com.intellij.openapi.util.Computable;
import java.util.Objects;

public abstract class WriteIntentReadAction {
    public static <T> T compute(Computable<T> operation) {
        Objects.requireNonNull(operation);
        return ApplicationManager.getApplication().runWriteIntentReadAction(operation::compute);
    }
}
