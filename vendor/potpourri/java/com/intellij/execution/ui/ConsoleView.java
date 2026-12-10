package com.intellij.execution.ui;

import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.openapi.actionSystem.AnAction;

public interface ConsoleView extends ExecutionConsole {
    void print(String text, ConsoleViewContentType type);
    void clear();
    void scrollTo(int offset);
    void attachToProcess(ProcessHandler process);
    void printHyperlink(String text, HyperlinkInfo link);
    int getContentSize();
    AnAction[] createConsoleActions();
}
