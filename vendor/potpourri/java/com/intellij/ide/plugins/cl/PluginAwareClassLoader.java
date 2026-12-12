package com.intellij.ide.plugins.cl;

import com.intellij.openapi.extensions.PluginDescriptor;

public interface PluginAwareClassLoader {
    PluginDescriptor getPluginDescriptor();
}
