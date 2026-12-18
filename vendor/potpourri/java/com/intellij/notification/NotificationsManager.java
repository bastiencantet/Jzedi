package com.intellij.notification;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.lang.reflect.Array;
import java.util.ArrayList;
import potpourri.WindowPool;

public abstract class NotificationsManager {
    public static NotificationsManager getNotificationsManager() {
        return ApplicationManager.getApplication().getService(Worker.class);
    }

    public abstract void showNotification(Notification notification, Project project);
    public abstract void expire(Notification notification);
    public abstract <T extends Notification> T[] getNotificationsOfType(Class<T> type, Project project);

    public static final class Worker extends NotificationsManager implements Disposable {
        private record Entry(Notification notification, Project project) {}
        private final Application owner = ApplicationManager.getApplication();
        private final ArrayList<Entry> entries = new ArrayList<>();
        private volatile boolean disposed;

        private boolean accepts(Project project) {
            if (disposed || WindowPool.isWindowDisposed(WindowPool.pluginCallerLoader())
                    || owner != ApplicationManager.getApplication()) return false;
            Project current = WindowPool.currentWindowProject();
            return project == null || (!project.isDisposed() && (current == null
                    ? !WindowPool.isHostedProject(project) : current == project));
        }

        @Override public void showNotification(Notification notification, Project project) {
            if (!accepts(project) || notification.isExpired()) return;
            synchronized (this) {
                if (disposed || entries.stream().anyMatch(e -> e.notification == notification)) return;
                if (entries.size() >= 128) entries.remove(0);
                entries.add(new Entry(notification, project));
            }
            notification.whenExpired(() -> remove(notification));
            if (notification.isExpired() || disposed) return;
            var bus = project == null ? owner.getMessageBus() : project.getMessageBus();
            bus.syncPublisher(Notifications.TOPIC).notify(notification);
            if (!notification.isExpired() && !notification.isShowingPopupSuppressed() && accepts(project))
                WindowPool.publishNotification(project, notification);
        }

        private synchronized void remove(Notification notification) {
            entries.removeIf(entry -> entry.notification == notification);
        }

        @Override public void expire(Notification notification) {
            if (disposed || owner != ApplicationManager.getApplication()) return;
            notification.expire();
        }

        @Override public <T extends Notification> T[] getNotificationsOfType(Class<T> type, Project project) {
            boolean allowed = accepts(project);
            var results = new ArrayList<T>();
            if (allowed) synchronized (this) {
                for (Entry entry : entries)
                    if (entry.project == project && !entry.notification.isExpired() && type.isInstance(entry.notification))
                        results.add(type.cast(entry.notification));
            }
            @SuppressWarnings("unchecked")
            T[] array = (T[]) Array.newInstance(type, results.size());
            return results.toArray(array);
        }

        @Override public synchronized void dispose() {
            disposed = true;
            entries.clear();
        }
    }
}
