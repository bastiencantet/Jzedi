package com.intellij.ide.plugins;

import com.intellij.openapi.extensions.PluginId;

/** Metadata for a plugin present on the current worker's classpath. */
public interface IdeaPluginDescriptor {
    PluginId getPluginId();
    String getName();
    String getVersion();
    boolean isEnabled();
    boolean isBundled();
}
