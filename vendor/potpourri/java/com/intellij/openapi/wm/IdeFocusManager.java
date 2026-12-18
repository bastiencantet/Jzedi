package com.intellij.openapi.wm;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.ActionCallback;
import com.intellij.openapi.util.ExpirableRunnable;
import java.awt.Component;
import java.awt.Window;
import java.util.Objects;
import javax.swing.JComponent;

public abstract class IdeFocusManager implements FocusRequestor {
    public ActionCallback requestFocusInProject(Component component, Project project) {
        return project != null && project.isDisposed() ? ActionCallback.REJECTED : requestFocus(component, false);
    }

    public abstract JComponent getFocusTargetFor(JComponent component);
    public abstract void doWhenFocusSettlesDown(Runnable action);
    public abstract void doWhenFocusSettlesDown(Runnable action, ModalityState modality);
    public abstract void doWhenFocusSettlesDown(ExpirableRunnable action);
    public abstract Component getFocusedDescendantFor(Component component);
    public ActionCallback requestDefaultFocus(boolean forced) { return ActionCallback.DONE; }
    public abstract boolean isFocusTransferEnabled();
    public abstract Component getFocusOwner();
    public abstract void runOnOwnContext(DataContext context, Runnable action);
    public abstract Component getLastFocusedFor(Window window);
    public abstract IdeFrame getLastFocusedFrame();
    public abstract Window getLastFocusedIdeWindow();
    public abstract void toFront(JComponent component);
    public static IdeFocusManager getInstance(Project project) { return getGlobalInstance(); }
    public static IdeFocusManager findInstanceByContext(DataContext context) { return getGlobalInstance(); }
    public static IdeFocusManager findInstanceByComponent(Component component) {
        Objects.requireNonNull(component);
        return getGlobalInstance();
    }
    public static IdeFocusManager findInstance() { return getGlobalInstance(); }
    public static IdeFocusManager getGlobalInstance() {
        return ApplicationManager.getApplication().getService(IdeFocusManager.class);
    }
    @Override public void dispose() {}
}
