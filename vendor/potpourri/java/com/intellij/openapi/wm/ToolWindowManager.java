package com.intellij.openapi.wm;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ex.ToolWindowManagerEx;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.SwingUtilities;

/** Only windows hosted in this project and worker are addressable. */
public abstract class ToolWindowManager {
    public static final Companion Companion = new Companion();

    public static final class Companion {
        private Companion() {}
        public ToolWindowManager getInstance(Project project) { return ToolWindowManager.getInstance(project); }
    }

    private final Project project;
    private final Map<String, ToolWindow> windows = new LinkedHashMap<>();

    protected ToolWindowManager(Project project) { this.project = project; }

    public static ToolWindowManager getInstance(Project project) {
        return ToolWindowManagerEx.getInstanceEx(project);
    }
    public final synchronized void attachWindow(ToolWindow window) {
        if (window.getProject() != project) throw new IllegalArgumentException("Unrelated tool window project");
        if (windows.putIfAbsent(window.getId(), window) != null)
            throw new IllegalStateException("Tool window already attached: " + window.getId());
    }
    public final synchronized void detachWindow(ToolWindow window) {
        String id = window.getId();
        if (windows.get(id) == window) windows.remove(id);
    }
    public synchronized ToolWindow getToolWindow(String id) { return windows.get(id); }
    public synchronized String[] getToolWindowIds() { return windows.keySet().toArray(String[]::new); }
    public synchronized String getActiveToolWindowId() {
        for (ToolWindow window : windows.values()) if (window.isActive()) return window.getId();
        return null;
    }
    public void invokeLater(Runnable action) { SwingUtilities.invokeLater(action); }
}
