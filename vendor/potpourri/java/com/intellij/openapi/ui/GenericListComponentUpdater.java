package com.intellij.openapi.ui;

import java.util.List;

public interface GenericListComponentUpdater<T> {
    void replaceModel(List<? extends T> values);
    void paintBusy(boolean busy);
}
