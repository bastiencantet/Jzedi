package com.intellij.openapi.wm;
import java.util.List;
import java.util.function.Supplier;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.ui.content.ContentManager;
import com.intellij.openapi.project.Project;

public interface ToolWindow {
    String getId();
    ToolWindowAnchor getAnchor();
    void setAnchor(ToolWindowAnchor anchor, Runnable callback);
    ToolWindowType getType();
    void setType(ToolWindowType type, Runnable callback);
    javax.swing.JComponent getComponent();
    javax.swing.Icon getIcon();
    void setIcon(javax.swing.Icon icon);
    String getTitle();
    void setTitle(String title);
    String getStripeTitle();
    Supplier<String> getStripeTitleProvider();
    void setStripeTitle(String title);
    void setStripeTitleProvider(Supplier<String> provider);
    Supplier<String> getStripeShortTitleProvider();
    void setStripeShortTitleProvider(Supplier<String> provider);
    void setHelpId(String helpId);
    String getHelpId();
    default void setAdditionalGearActions(ActionGroup group) {}
    default void setTitleActions(List<? extends AnAction> actions) {}
    Project getProject();
    ContentManager getContentManager();
    default com.intellij.openapi.Disposable getDisposable() { return getContentManager(); }
    boolean isAvailable();
    void setAvailable(boolean available);
    boolean isVisible();
    default boolean isAutoHide() { return false; }
    default boolean isDisposed() { return getProject().isDisposed(); }
    boolean isActive();
    boolean isShowStripeButton();
    void setShowStripeButton(boolean show);
    void show(Runnable callback);
    void hide(Runnable callback);
    void activate(Runnable callback);
    default void activate(Runnable callback, boolean focusContents) {
        activate(() -> {
            if (focusContents) getComponent().requestFocusInWindow();
            if (callback != null) callback.run();
        });
    }
    default void show() { show(null); }
    default void hide() { hide(null); }
}
