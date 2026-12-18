package com.intellij.ide.trustedProjects;

import com.intellij.openapi.project.Project;
import com.intellij.util.ThreeState;
import java.io.IOException;
import java.nio.file.Path;
import potpourri.WindowPool;

/** A window receives a project root only after the host's trust and consent checks. */
public final class TrustedProjects {
    public static final TrustedProjects INSTANCE = new TrustedProjects();
    private TrustedProjects() {}
    public static boolean isProjectTrusted(Project project) { return INSTANCE.getProjectTrustedState(project) == ThreeState.YES; }
    public static boolean isProjectTrusted(Path path) { return INSTANCE.getProjectTrustedState(path) == ThreeState.YES; }
    public static boolean isProjectTrusted(Path path, Project project) {
        return INSTANCE.getProjectTrustedState(path, project) == ThreeState.YES;
    }
    public ThreeState getProjectTrustedState(Project project) {
        if (project == null || project != WindowPool.currentWindowProject() || project.isDisposed()
                || project.getBasePath() == null) return ThreeState.UNSURE;
        return getProjectTrustedState(Path.of(project.getBasePath()), project);
    }
    public ThreeState getProjectTrustedState(Path path) { return getProjectTrustedState(path, WindowPool.currentWindowProject()); }
    public ThreeState getProjectTrustedState(Path path, Project project) {
        if (project == null || project != WindowPool.currentWindowProject() || project.isDisposed()
                || project.getBasePath() == null || path == null || !path.isAbsolute()) return ThreeState.UNSURE;
        try {
            var root = Path.of(project.getBasePath()).toRealPath();
            return path.toRealPath().startsWith(root) ? ThreeState.YES : ThreeState.UNSURE;
        } catch (IOException | SecurityException unavailable) { return ThreeState.UNSURE; }
    }
    public boolean isTrustedCheckDisabled() { return false; }
    public static void setProjectTrusted(Project project, boolean trusted) { throw hostOnly(); }
    public static void setProjectTrusted(Path path, boolean trusted) { throw hostOnly(); }
    public static void setProjectTrusted(Path path, Project project, boolean trusted) { throw hostOnly(); }
    private static UnsupportedOperationException hostOnly() {
        return new UnsupportedOperationException("Project trust is managed by the host");
    }
}
