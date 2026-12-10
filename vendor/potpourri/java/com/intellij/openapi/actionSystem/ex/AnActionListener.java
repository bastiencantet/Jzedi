package com.intellij.openapi.actionSystem.ex;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionResult;
import com.intellij.util.messages.Topic;

public interface AnActionListener extends java.util.EventListener {
    Topic<AnActionListener> TOPIC = new Topic<>(AnActionListener.class, Topic.BroadcastDirection.NONE);
    default void beforeActionPerformed(AnAction action, AnActionEvent event) {}
    default void afterActionPerformed(AnAction action, AnActionEvent event, AnActionResult result) {}
}
