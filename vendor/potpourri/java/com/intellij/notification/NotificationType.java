package com.intellij.notification;

import java.util.Collection;

public enum NotificationType {
    IDE_UPDATE, INFORMATION, WARNING, ERROR;

    public static NotificationType getDominatingType(Collection<? extends Notification> notifications) {
        NotificationType result = null;
        for (Notification notification : notifications) {
            NotificationType type = notification.getType();
            if (type == ERROR) return ERROR;
            if (type == WARNING) result = WARNING;
            else if (result == null) result = INFORMATION;
        }
        return result;
    }
}
