package com.intellij.openapi.wm;

import com.intellij.openapi.project.Project;
import javax.swing.JFrame;

/** The action bridge has no Swing project frame. */
public class WindowManager {
    private static final WindowManager HEADLESS = new WindowManager();
    public static WindowManager getInstance() { return HEADLESS; }
    public JFrame getFrame(Project project) { return null; }
}
