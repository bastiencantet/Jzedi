package com.intellij.notification;

import com.intellij.openapi.project.Project;
import com.intellij.util.messages.Topic;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.util.concurrent.TimeUnit;

public interface Notifications {
    Topic<Notifications> TOPIC = new Topic<>("Notifications", Notifications.class, Topic.BroadcastDirection.NONE);
    String SYSTEM_MESSAGES_GROUP_ID = "System Messages";

    default void notify(Notification notification) {}
    default void register(String id, NotificationDisplayType type) { register(id, type, true); }
    default void register(String id, NotificationDisplayType type, boolean log) { register(id, type, log, false); }
    default void register(String id, NotificationDisplayType type, boolean log, boolean readAloud) {
        register(id, type, log, readAloud, null);
    }
    default void register(String id, NotificationDisplayType type, boolean log, boolean readAloud, String toolWindow) {
        NotificationGroupManager.registry().register(new NotificationGroup(id, type, log, toolWindow, null));
    }

    final class Bus {
        private Bus() {}
        public static void notify(Notification notification) { notify(notification, null); }
        public static void notifyAndHide(Notification notification, Project project) {
            // Both supported SDKs publish transient notices on the application bus.
            notify(notification);
            if (notification.isExpired()) return;
            var timer = AppExecutorUtil.getAppScheduledExecutorService()
                    .schedule(notification::expire, 5, TimeUnit.SECONDS);
            notification.whenExpired(() -> timer.cancel(false));
        }
        public static void notify(Notification notification, Project project) {
            NotificationsManager.getNotificationsManager().showNotification(notification, project);
        }
    }
}
