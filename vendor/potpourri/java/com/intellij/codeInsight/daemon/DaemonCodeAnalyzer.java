package com.intellij.codeInsight.daemon;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.util.SimpleModificationTracker;

/** Tracks invalidations of the project analysis shown by bridge windows. */
public final class DaemonCodeAnalyzer implements ModificationTracker {
    private final Project project;
    private final SimpleModificationTracker changes = new SimpleModificationTracker();

    private DaemonCodeAnalyzer(Project project) { this.project = project; }
    public static DaemonCodeAnalyzer getInstance(Project project) {
        return project.getService(DaemonCodeAnalyzer.class);
    }

    public void restart() {
        if (project.isDisposed()) return;
        changes.incModificationCount();
        potpourri.WindowPool.uiChangeNotifier().run();
    }

    public void restart(com.intellij.psi.PsiFile file, Object reason) {
        java.util.Objects.requireNonNull(file, "file");
        java.util.Objects.requireNonNull(reason, "reason");
        if (project.isDisposed()) return;
        var caller = potpourri.WindowPool.windowOwnerOf(potpourri.WindowPool.pluginCallerLoader());
        if (file.getProject() != project || (caller != null && potpourri.WindowPool.windowProjectOf(caller) != project))
            throw new IllegalArgumentException("Analysis file belongs to another project");
        if (!file.isValid()) return;
        var source = file.getVirtualFile();
        if (source == null || java.util.Arrays.stream(
                com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getOpenFiles())
                .noneMatch(open -> open == source)) return;
        restart();
    }

    @Override public long getModificationCount() { return changes.getModificationCount(); }
}
