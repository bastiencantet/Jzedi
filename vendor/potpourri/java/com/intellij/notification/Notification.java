package com.intellij.notification;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.project.Project;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.swing.Icon;
import potpourri.WindowPool;

public class Notification {
    public static final DataKey<Notification> KEY = DataKey.create("Notification");
    private final String groupId;
    private volatile String title;
    private volatile String content;
    private final NotificationType type;
    private final List<AnAction> actions = new ArrayList<>();
    private final List<Runnable> expiration = new ArrayList<>();
    private volatile String subtitle = "";
    private boolean expired;
    private volatile Icon icon;

    public Notification(String groupId, String title, String content, NotificationType type) {
        this.groupId = Objects.requireNonNull(groupId);
        this.title = Objects.requireNonNull(title);
        this.content = Objects.requireNonNull(content);
        this.type = Objects.requireNonNull(type);
    }

    public String getGroupId() { return groupId; }
    public String getTitle() { return title; }
    public String getSubtitle() { return subtitle; }
    public String getContent() { return content; }
    public NotificationType getType() { return type; }
    public synchronized List<AnAction> getActions() { return List.copyOf(actions); }
    public synchronized boolean isExpired() { return expired; }

    public Icon getIcon() { return icon; }

    public Notification setIcon(Icon value) {
        icon = value;
        return this;
    }

    public Notification setTitle(String value) {
        title = value == null ? "" : value;
        return this;
    }

    public Notification setTitle(String title, String subtitle) {
        return setTitle(title).setSubtitle(subtitle);
    }

    public Notification setContent(String value) {
        content = value == null ? "" : value;
        return this;
    }

    public Notification setSubtitle(String value) {
        subtitle = value == null ? "" : value;
        return this;
    }

    public synchronized Notification addAction(AnAction action) {
        if (action != null) actions.add(action);
        return this;
    }

    public Notification addActions(Collection<? extends AnAction> entries) {
        entries.forEach(this::addAction);
        return this;
    }

    public Notification whenExpired(Runnable callback) {
        synchronized (this) {
            if (!expired) {
                expiration.add(callback);
                return this;
            }
        }
        callback.run();
        return this;
    }

    public void expire() {
        List<Runnable> callbacks;
        synchronized (this) {
            if (expired) return;
            expired = true;
            callbacks = List.copyOf(expiration);
            expiration.clear();
        }
        callbacks.forEach(Runnable::run);
    }

    public void notify(Project project) {
        if (!isExpired()) WindowPool.publishNotification(project, this);
    }
}
