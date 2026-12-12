package com.intellij.openapi.vcs.changes.ui;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindowManager;

/** Reads the current selection of a version control window already attached to this project. */
public final class ChangesViewContentManager implements ChangesViewContentI {
    public static final String TOOLWINDOW_ID = "Version Control";
    public static final String COMMIT_TOOLWINDOW_ID = "Commit";
    public static final Companion Companion = new Companion();
    private final Project project;

    private ChangesViewContentManager(Project project) { this.project = project; }

    public static ChangesViewContentI getInstance(Project project) {
        return project.isDisposed() ? null : project.getService(ChangesViewContentManager.class);
    }

    public static final class Companion {
        private Companion() {}
        public ChangesViewContentI getInstance(Project project) {
            return ChangesViewContentManager.getInstance(project);
        }
    }

    @Override public <T> T getActiveComponent(Class<T> type) {
        if (project.isDisposed()) return null;
        var windows = ToolWindowManager.getInstance(project);
        for (var id : new String[]{TOOLWINDOW_ID, COMMIT_TOOLWINDOW_ID}) {
            var window = windows.getToolWindow(id);
            if (window == null || window.isDisposed()) continue;
            var contents = window.getContentManager();
            if (contents.isDisposed()) continue;
            var selected = contents.getSelectedContent();
            if (selected != null && type.isInstance(selected.getComponent())) return type.cast(selected.getComponent());
        }
        return null;
    }
}
