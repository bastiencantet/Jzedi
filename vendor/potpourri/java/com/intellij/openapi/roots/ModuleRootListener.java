package com.intellij.openapi.roots;

import com.intellij.util.messages.Topic;

public interface ModuleRootListener {
    Topic<ModuleRootListener> TOPIC = new Topic<>(ModuleRootListener.class, Topic.BroadcastDirection.NONE);
    default void beforeRootsChange(ModuleRootEvent event) {}
    default void rootsChanged(ModuleRootEvent event) {}
}
