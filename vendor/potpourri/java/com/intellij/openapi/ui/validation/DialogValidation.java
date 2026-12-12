package com.intellij.openapi.ui.validation;

import com.intellij.openapi.ui.ValidationInfo;

@FunctionalInterface
public interface DialogValidation {
    ValidationInfo validate();

    @FunctionalInterface
    interface WithParameter<T> {
        DialogValidation curry(T value);
    }
}
