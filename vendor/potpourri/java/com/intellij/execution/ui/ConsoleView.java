package com.intellij.execution.ui;

import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.openapi.actionSystem.AnAction;

public interface ConsoleView extends ExecutionConsole {
    void addMessageFilter(com.intellij.execution.filters.Filter filter);
    void print(String text, ConsoleViewContentType type);
    void clear();
    default void requestScrollingToEnd() { scrollTo(getContentSize()); }
    void setOutputPaused(boolean paused);
    boolean isOutputPaused();
    boolean hasDeferredOutput();
    void performWhenNoDeferredOutput(Runnable action);
    void setHelpId(String helpId);
    boolean canPause();
    void allowHeavyFilters();
    default ConsoleViewPlace getPlace() { return ConsoleViewPlace.UNKNOWN; }
    void scrollTo(int offset);
    void attachToProcess(ProcessHandler process);
    void printHyperlink(String text, HyperlinkInfo link);
    int getContentSize();
    AnAction[] createConsoleActions();
}
