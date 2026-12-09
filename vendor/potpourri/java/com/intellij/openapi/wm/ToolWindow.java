package com.intellij.openapi.wm;
import com.intellij.ui.content.ContentManager;
import com.intellij.openapi.project.Project;

public interface ToolWindow {
    String getId();
    Project getProject();
    ContentManager getContentManager();
    default boolean isAvailable() { return true; }
    default boolean isVisible() { return true; }
}
