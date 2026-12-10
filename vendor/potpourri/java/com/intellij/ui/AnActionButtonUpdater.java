package com.intellij.ui;

import com.intellij.openapi.actionSystem.AnActionEvent;

@FunctionalInterface
public interface AnActionButtonUpdater {
    boolean isEnabled(AnActionEvent event);
}
