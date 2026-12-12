package com.intellij.ide.plugins;

import com.intellij.openapi.extensions.PluginId;

public final class PluginManager {
    private PluginManager() {}

    public static IdeaPluginDescriptor getPlugin(PluginId id) {
        return PluginManagerCore.getPlugin(id);
    }

    public static boolean isPluginInstalled(PluginId id) {
        return PluginManagerCore.isPluginInstalled(id);
    }
}
