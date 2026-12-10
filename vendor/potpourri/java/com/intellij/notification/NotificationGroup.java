package com.intellij.notification;

import java.util.Objects;

public final class NotificationGroup {
    private final String id;

    NotificationGroup(String id) { this.id = Objects.requireNonNull(id); }

    public String getDisplayId() { return id; }

    public Notification createNotification(String content, NotificationType type) {
        return createNotification("", content, type);
    }

    public Notification createNotification(String title, String content, NotificationType type) {
        return new Notification(id, title, content, type);
    }
}
