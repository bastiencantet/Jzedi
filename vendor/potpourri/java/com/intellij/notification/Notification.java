package com.intellij.notification;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.project.Project;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.swing.Icon;
import com.intellij.openapi.actionSystem.AnActionEvent;

public class Notification {
    public static final DataKey<Notification> KEY = DataKey.create("Notification");
    private final long timestamp = System.currentTimeMillis();
    public final String id = timestamp + "." + System.identityHashCode(this);
    private volatile NotificationListener listener;
    public enum CollapseActionsDirection { KEEP_LEFTMOST, KEEP_RIGHTMOST }
    private volatile CollapseActionsDirection collapse = CollapseActionsDirection.KEEP_LEFTMOST;
    private volatile boolean suggestion;
    private volatile boolean importantSuggestion;
    private volatile boolean removeWhenExpired;
    private volatile boolean addExtraAction;
    private volatile Boolean important;
    private volatile boolean suppress;
    private volatile String displayId;
    private volatile String toolWindowId;
    private volatile String dropDownText;
    private volatile AnAction contextHelpAction;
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

    public Notification(String groupId, String content, NotificationType type) {
        this(groupId, "", content, type);
    }

    public Notification(String groupId, Icon icon, NotificationType type) {
        this(groupId, "", "", type);
        this.icon = icon;
    }

    public Notification(String groupId, String title, String content, NotificationType type, NotificationListener listener) {
        this(groupId, title, content, type);
        this.listener = listener;
    }

    public Notification(String groupId, Icon icon, String title, String subtitle, String content, NotificationType type,
                        NotificationListener listener) {
        this(groupId, title, content, type, listener);
        this.icon = icon;
        setSubtitle(subtitle);
    }

    public static Notification get(AnActionEvent event) { return event.getRequiredData(KEY); }
    public long getTimestamp() { return timestamp; }
    public String getDisplayId() { return displayId; }
    public Notification setDisplayId(String value) { displayId = value; return this; }
    public String getToolWindowId() { return toolWindowId; }
    public Notification setToolWindowId(String value) { toolWindowId = value; return this; }
    public String getDropDownText() { return dropDownText; }
    public Notification setDropDownText(String value) { dropDownText = value; return this; }
    public AnAction getContextHelpAction() { return contextHelpAction; }
    public Notification setContextHelpAction(AnAction value) { contextHelpAction = value; return this; }
    public NotificationListener getListener() { return listener; }
    public Notification setListener(NotificationListener value) { listener = value; return this; }
    public Notification setImportant(boolean value) { important = value; return this; }
    public synchronized boolean isImportant() { return important != null ? important : listener != null || !actions.isEmpty(); }
    public boolean isShowingPopupSuppressed() { return suppress; }
    public void setSuppressShowingPopup(boolean value) { suppress = value; }
    public boolean isSuggestionType() { return suggestion; }
    public Notification setSuggestionType(boolean value) { suggestion = value; return this; }
    public boolean isImportantSuggestion() { return importantSuggestion; }
    public Notification setImportantSuggestion(boolean value) { importantSuggestion = value; return this; }
    public boolean isRemoveWhenExpired() { return removeWhenExpired; }
    public Notification setRemoveWhenExpired(boolean value) { removeWhenExpired = value; return this; }
    public boolean isAddExtraAction() { return addExtraAction; }
    public Notification setAddExtraAction(boolean value) { addExtraAction = value; return this; }
    public CollapseActionsDirection getCollapseDirection() { return collapse; }
    public Notification setCollapseDirection(CollapseActionsDirection direction) {
        collapse = Objects.requireNonNull(direction);
        return this;
    }
    public void hideBalloon() {
        suppress = true;
        potpourri.WindowPool.uiChangeNotifier().run();
    }
    public boolean hasTitle() { return !isEmpty(title) || !isEmpty(subtitle); }
    public boolean hasContent() { return !isEmpty(content); }
    public static boolean isEmpty(String value) {
        return value == null || value.isBlank() || value.replaceAll("<[^<>]*>", "").isBlank();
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
        if (!isExpired()) Notifications.Bus.notify(this, project);
    }
}
