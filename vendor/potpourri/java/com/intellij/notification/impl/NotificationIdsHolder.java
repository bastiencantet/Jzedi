package com.intellij.notification.impl;

import com.intellij.openapi.extensions.ExtensionPointName;
import java.util.List;

public interface NotificationIdsHolder {
    ExtensionPointName<NotificationIdsHolder> EP_NAME =
            ExtensionPointName.create("com.intellij.statistics.notificationIdsHolder");
    List<String> getNotificationIds();
}
