package com.intellij.ide;

import com.intellij.openapi.actionSystem.DataContext;

public interface PasteProvider {
    void performPaste(DataContext context);
    boolean isPastePossible(DataContext context);
    boolean isPasteEnabled(DataContext context);
}
