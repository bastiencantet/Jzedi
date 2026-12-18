package com.intellij.notification;

import com.intellij.openapi.project.Project;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class SingletonNotificationManager {
    private final String groupId;
    private final NotificationType type;
    private final AtomicReference<Notification> current = new AtomicReference<>();

    public SingletonNotificationManager(String groupId, NotificationType type) {
        this.groupId = groupId;
        this.type = type;
    }

    public void notify(String title, String content, Project project) {
        notify(title, content, project, notification -> {});
    }

    public void notify(String title, String content, Project project, Consumer<Notification> customizer) {
        var next = NotificationGroupManager.getInstance().getNotificationGroup(groupId)
                .createNotification(title, content, type);
        customizer.accept(next);
        if (next.isExpired() || (project != null && project.isDisposed())) return;
        var previous = current.getAndSet(next);
        next.whenExpired(() -> current.compareAndSet(next, null));
        if (previous != null) previous.expire();
        if (current.get() == next) next.notify(project);
    }

    public void clear() {
        var previous = current.getAndSet(null);
        if (previous != null) previous.expire();
    }
}
