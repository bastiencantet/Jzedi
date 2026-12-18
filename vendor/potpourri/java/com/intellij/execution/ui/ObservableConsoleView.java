package com.intellij.execution.ui;

import com.intellij.openapi.Disposable;
import java.util.Collection;

public interface ObservableConsoleView {
    void addChangeListener(ChangeListener listener, Disposable parent);

    interface ChangeListener {
        default void contentAdded(Collection<? extends ConsoleViewContentType> types) {}
        default void textAdded(String text, ConsoleViewContentType type) {}
    }
}
