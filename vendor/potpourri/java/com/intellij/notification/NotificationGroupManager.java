package com.intellij.notification;

import com.intellij.openapi.application.ApplicationManager;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

public interface NotificationGroupManager {
    static Registry registry() { return ApplicationManager.getApplication().getService(Registry.class); }
    static NotificationGroupManager getInstance() { return registry(); }
    NotificationGroup getNotificationGroup(String id);
    boolean isGroupRegistered(String id);
    default boolean isRegisteredNotificationId(String id) {
        for (var holder : com.intellij.notification.impl.NotificationIdsHolder.EP_NAME.getExtensionList())
            if (holder.getNotificationIds().contains(id)) return true;
        return false;
    }
    Collection<NotificationGroup> getRegisteredNotificationGroups();

    final class Registry implements NotificationGroupManager {
        private final LinkedHashMap<String, NotificationGroup> groups = new LinkedHashMap<>();
        synchronized NotificationGroup register(NotificationGroup group) {
            groups.put(group.getDisplayId(), group);
            return group;
        }
        @Override public synchronized NotificationGroup getNotificationGroup(String id) {
            return groups.computeIfAbsent(id, NotificationGroup::new);
        }
        @Override public synchronized boolean isGroupRegistered(String id) { return groups.containsKey(id); }
        @Override public synchronized Collection<NotificationGroup> getRegisteredNotificationGroups() {
            return List.copyOf(groups.values());
        }
    }
}
