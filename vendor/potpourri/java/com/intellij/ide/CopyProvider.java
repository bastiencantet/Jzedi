package com.intellij.ide;

import com.intellij.openapi.actionSystem.DataContext;

public interface CopyProvider {
    void performCopy(DataContext context);
    boolean isCopyEnabled(DataContext context);
    boolean isCopyVisible(DataContext context);
}
