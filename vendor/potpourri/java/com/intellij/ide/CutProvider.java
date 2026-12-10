package com.intellij.ide;

import com.intellij.openapi.actionSystem.DataContext;

public interface CutProvider {
    void performCut(DataContext context);
    boolean isCutEnabled(DataContext context);
    boolean isCutVisible(DataContext context);
}
