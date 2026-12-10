package com.intellij.openapi.wm;
import com.intellij.ui.content.ContentManager;
import com.intellij.openapi.project.Project;

public interface ToolWindow {
    String getId();
    Project getProject();
    ContentManager getContentManager();
    boolean isAvailable();
    void setAvailable(boolean available);
    boolean isVisible();
    boolean isActive();
    boolean isShowStripeButton();
    void setShowStripeButton(boolean show);
    void show(Runnable callback);
    void hide(Runnable callback);
    void activate(Runnable callback);
    default void show() { show(null); }
    default void hide() { hide(null); }
}
