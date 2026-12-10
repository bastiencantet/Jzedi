package com.intellij.openapi.wm.ex;

import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.util.messages.Topic;

public interface ToolWindowManagerListener {
    Topic<ToolWindowManagerListener> TOPIC = new Topic<>(
            ToolWindowManagerListener.class, Topic.BroadcastDirection.NONE);

    enum ToolWindowManagerEventType { SetToolWindowAutoHide, SetToolWindowType }

    default void toolWindowShown(ToolWindow window) {}
    default void stateChanged(ToolWindowManager manager, ToolWindowManagerEventType change) {}
}
