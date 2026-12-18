package com.intellij.notification;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.actionSystem.AnActionEvent;

public class BrowseNotificationAction extends NotificationAction {
    private final String url;
    public BrowseNotificationAction(String text, String url) {
        super(text);
        this.url = url;
    }

    @Override public void actionPerformed(AnActionEvent event, Notification notification) {
        BrowserUtil.browse(url);
    }
}
