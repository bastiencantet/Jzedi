package com.intellij.execution.filters;

import com.intellij.execution.ui.ConsoleView;
import java.util.List;

public abstract class TextConsoleBuilder {
    public abstract ConsoleView getConsole();
    public abstract void addFilter(Filter filter);
    public abstract void setViewer(boolean viewer);
    public TextConsoleBuilder filters(Filter... filters) { return filters(List.of(filters)); }
    public TextConsoleBuilder filters(List<? extends Filter> filters) { filters.forEach(this::addFilter); return this; }
    public void setUseOwnModalityStateForUpdates(boolean value) {}
}
