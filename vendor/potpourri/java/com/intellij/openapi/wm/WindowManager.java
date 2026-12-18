package com.intellij.openapi.wm;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/** Inspect only the frame associated with the caller. A headless window has no native frame. */
public abstract class WindowManager {
    public static WindowManager getInstance() {
        return ApplicationManager.getApplication().getService(WindowManager.class);
    }

    private final Set<Window> excluded = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    public boolean isNotSuggestAsParent(Window window) { return excluded.contains(window); }
    public void doNotSuggestAsParent(Window window) { if (window != null) excluded.add(window); }

    public Window suggestParentWindow(Project project) {
        Window frame = getFrame(project);
        return frame == null || !frame.isShowing() || isNotSuggestAsParent(frame) ? null : frame;
    }

    public IdeFrame getIdeFrame(Project project) {
        var frame = IdeFocusManager.getGlobalInstance().getLastFocusedFrame();
        if (frame == null || (project != null && project != frame.getProject())) return null;
        return frame.getProject() != null && frame.getProject().isDisposed() ? null : frame;
    }

    public IdeFrame[] getAllProjectFrames() {
        var frame = getIdeFrame(null);
        return frame == null || frame.getProject() == null ? new IdeFrame[0] : new IdeFrame[] {frame};
    }

    public JFrame getFrame(Project project) {
        var frame = getIdeFrame(project);
        if (frame instanceof JFrame peer) return peer;
        if (frame == null || frame.getComponent() == null) return null;
        return SwingUtilities.getWindowAncestor(frame.getComponent()) instanceof JFrame peer ? peer : null;
    }

    public StatusBar getStatusBar(Project project) {
        var frame = getIdeFrame(project);
        return frame == null ? null : frame.getStatusBar();
    }

    public StatusBar getStatusBar(Component component, Project project) {
        var frame = getIdeFrame(project);
        if (frame == null || (component != null && !SwingUtilities.isDescendingFrom(component, frame.getComponent())))
            return null;
        return frame.getStatusBar();
    }

    public JFrame findVisibleFrame() {
        var frame = getFrame(null);
        return frame != null && frame.isShowing() ? frame : null;
    }

    public Component getFocusedComponent(Window window) {
        return IdeFocusManager.getGlobalInstance().getLastFocusedFor(window);
    }

    public Component getFocusedComponent(Project project) {
        var frame = getIdeFrame(project);
        return frame == null ? null : IdeFocusManager.getGlobalInstance().getFocusedDescendantFor(frame.getComponent());
    }

    public Window getMostRecentFocusedWindow() { return IdeFocusManager.getGlobalInstance().getLastFocusedIdeWindow(); }

    public boolean isInsideScreenBounds(int x, int y, int width) {
        if (GraphicsEnvironment.isHeadless() || width < 0) return false;
        for (var screen : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            var bounds = screen.getDefaultConfiguration().getBounds();
            if (bounds.contains(x, y) && x + (long) width <= bounds.getMaxX()) return true;
        }
        return false;
    }

    public boolean isFullScreenSupportedInCurrentOS() {
        return !GraphicsEnvironment.isHeadless()
                && GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().isFullScreenSupported();
    }

    public static final class Local extends WindowManager {}
}
