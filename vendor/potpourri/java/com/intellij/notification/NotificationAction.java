package com.intellij.notification;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import java.util.Objects;
import java.util.function.Supplier;

public abstract class NotificationAction extends DumbAwareAction {
    public NotificationAction(String text) { super(text); }
    public NotificationAction(Supplier<String> text) { super(text); }

    @Override public void actionPerformed(AnActionEvent event) {
        actionPerformed(event, event.getRequiredData(Notification.KEY));
    }

    public abstract void actionPerformed(AnActionEvent event, Notification notification);

    public static NotificationAction createSimple(String text, Runnable action) {
        Objects.requireNonNull(action);
        return new NotificationAction(text) {
            @Override public void actionPerformed(AnActionEvent event, Notification notification) {
                action.run();
            }
        };
    }
}
