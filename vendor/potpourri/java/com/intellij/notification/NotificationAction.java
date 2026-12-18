package com.intellij.notification;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

public abstract class NotificationAction extends DumbAwareAction {
    public NotificationAction(String text) { super(text); }
    public NotificationAction(Supplier<String> text) { super(text); }

    @Override public void actionPerformed(AnActionEvent event) {
        actionPerformed(event, event.getRequiredData(Notification.KEY));
    }

    public abstract void actionPerformed(AnActionEvent event, Notification notification);

    private static NotificationAction make(Supplier<String> text, String actionId, boolean expire,
            BiConsumer<? super AnActionEvent, ? super Notification> action) {
        Objects.requireNonNull(action);
        NotificationAction result = new NotificationAction(text) {
            @Override public void actionPerformed(AnActionEvent event, Notification notification) {
                action.accept(event, notification);
                if (expire) notification.expire();
            }
        };
        if (actionId != null) result.getTemplatePresentation().putClientProperty("notification.actionId", actionId);
        return result;
    }

    public static NotificationAction create(String text, BiConsumer<? super AnActionEvent, ? super Notification> action) {
        return create(() -> text, action);
    }
    public static NotificationAction create(String text, String id, BiConsumer<? super AnActionEvent, ? super Notification> action) {
        return make(() -> text, id, false, action);
    }
    public static NotificationAction create(Supplier<String> text, BiConsumer<? super AnActionEvent, ? super Notification> action) {
        return make(text, null, false, action);
    }
    public static NotificationAction createExpiring(String text, String id, BiConsumer<? super AnActionEvent, ? super Notification> action) {
        return make(() -> text, id, true, action);
    }
    public static NotificationAction createExpiring(String text, BiConsumer<? super AnActionEvent, ? super Notification> action) {
        return createExpiring(text, null, action);
    }
    public static NotificationAction createSimple(String text, Runnable action) {
        return createSimple(() -> text, action);
    }
    public static NotificationAction createSimple(String text, String id, Runnable action) {
        Objects.requireNonNull(action);
        return create(text, id, (event, notification) -> action.run());
    }
    public static NotificationAction createSimple(Supplier<String> text, Runnable action) {
        Objects.requireNonNull(action);
        return create(text, (event, notification) -> action.run());
    }
    public static NotificationAction createSimpleExpiring(String text, Runnable action) {
        return createSimpleExpiring(text, null, action);
    }
    public static NotificationAction createSimpleExpiring(String text, String id, Runnable action) {
        Objects.requireNonNull(action);
        return createExpiring(text, id, (event, notification) -> action.run());
    }
}
