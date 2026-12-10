package com.intellij.openapi.wm.ex;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindowManager;

public class ToolWindowManagerEx extends ToolWindowManager {
    private ToolWindowManagerEx(Project project) { super(project); }
    public static ToolWindowManagerEx getInstanceEx(Project project) {
        return project.getService(ToolWindowManagerEx.class);
    }
}
