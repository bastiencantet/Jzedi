package com.intellij.notification;

import com.intellij.ide.BrowserUtil;
import javax.swing.event.HyperlinkEvent;

@FunctionalInterface
public interface NotificationListener {
    NotificationListener URL_OPENING_LISTENER = new UrlOpeningListener(true);

    class UrlOpeningListener extends Adapter {
        private final boolean expire;
        public UrlOpeningListener(boolean expire) { this.expire = expire; }
        @Override protected void hyperlinkActivated(Notification notification, HyperlinkEvent event) {
            BrowserUtil.browse(event.getURL() == null ? event.getDescription() : event.getURL().toExternalForm());
            if (expire) notification.expire();
        }
    }

    void hyperlinkUpdate(Notification notification, HyperlinkEvent event);

    abstract class Adapter implements NotificationListener {
        @Override public final void hyperlinkUpdate(Notification notification, HyperlinkEvent event) {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) hyperlinkActivated(notification, event);
        }
        protected abstract void hyperlinkActivated(Notification notification, HyperlinkEvent event);
    }
}
