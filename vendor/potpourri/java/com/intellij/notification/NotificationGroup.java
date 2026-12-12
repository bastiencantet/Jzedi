package com.intellij.notification;

import com.intellij.openapi.ui.MessageType;
import java.util.Objects;
import javax.swing.Icon;
import kotlin.jvm.internal.DefaultConstructorMarker;

public final class NotificationGroup {
    private final String id;
    private final NotificationDisplayType displayType;
    private final boolean logByDefault;
    private final String toolWindowId;
    private final Icon icon;

    NotificationGroup(String id) { this(id, NotificationDisplayType.BALLOON, true, null, null); }

    public NotificationGroup(String id, NotificationDisplayType displayType, boolean logByDefault,
                             String toolWindowId, Icon icon) {
        this.id = Objects.requireNonNull(id);
        this.displayType = Objects.requireNonNull(displayType);
        this.logByDefault = logByDefault;
        this.toolWindowId = toolWindowId;
        this.icon = icon;
    }

    public NotificationGroup(String id, NotificationDisplayType displayType, boolean logByDefault,
                             String toolWindowId, Icon icon, int defaults, DefaultConstructorMarker marker) {
        this(id, displayType, (defaults & 4) != 0 || logByDefault,
            (defaults & 8) == 0 ? toolWindowId : null, (defaults & 16) == 0 ? icon : null);
    }

    public static NotificationGroup findRegisteredGroup(String id) {
        return NotificationGroupManager.getInstance().getNotificationGroup(id);
    }

    public static NotificationGroup balloonGroup(String id) { return new NotificationGroup(id); }

    public String getDisplayId() { return id; }
    public NotificationDisplayType getDisplayType() { return displayType; }
    public boolean isLogByDefault() { return logByDefault; }
    public String getToolWindowId() { return toolWindowId; }
    public Icon getIcon() { return icon; }

    public Notification createNotification(String content, MessageType type) {
        return createNotification(content, type.toNotificationType());
    }

    public Notification createNotification(String content, NotificationType type) {
        return createNotification("", content, type);
    }

    public Notification createNotification(String title, String content, NotificationType type) {
        return new Notification(id, title, content, type).setIcon(icon);
    }
}
