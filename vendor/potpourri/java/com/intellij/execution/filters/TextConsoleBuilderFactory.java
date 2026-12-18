package com.intellij.execution.filters;

import com.intellij.execution.impl.ConsoleViewImpl;
import com.intellij.execution.ui.ConsoleView;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.search.GlobalSearchScope;
import java.util.ArrayList;
import java.util.Objects;

public abstract class TextConsoleBuilderFactory {
    public abstract TextConsoleBuilder createBuilder(Project project);
    public abstract TextConsoleBuilder createBuilder(Project project, GlobalSearchScope scope);

    public static TextConsoleBuilderFactory getInstance() {
        return ApplicationManager.getApplication().getService(LocalFactory.class);
    }

    private static final class LocalFactory extends TextConsoleBuilderFactory {
        @Override public TextConsoleBuilder createBuilder(Project project) {
            return createBuilder(project, project == null ? null : GlobalSearchScope.allScope(project));
        }
        @Override public TextConsoleBuilder createBuilder(Project project, GlobalSearchScope scope) {
            if (project != null && project.isDisposed()) throw new IllegalStateException("The console project is closed");
            var current = potpourri.WindowPool.currentWindowProject();
            if (project != null && current != null && current != project)
                throw new IllegalArgumentException("The console belongs to a different project");
            return new TextConsoleBuilder() {
                private final ArrayList<Filter> filters = new ArrayList<>();
                private boolean viewer;
                private boolean ownModality;

                @Override public ConsoleView getConsole() {
                    var console = new ConsoleViewImpl(project, scope, viewer, true);
                    console.setUseOwnModalityForUpdates(ownModality);
                    filters.forEach(console::addMessageFilter);
                    return console;
                }
                @Override public void addFilter(Filter filter) { filters.add(Objects.requireNonNull(filter)); }
                @Override public void setViewer(boolean value) { viewer = value; }
                @Override public void setUseOwnModalityStateForUpdates(boolean value) { ownModality = value; }
            };
        }
    }
}
