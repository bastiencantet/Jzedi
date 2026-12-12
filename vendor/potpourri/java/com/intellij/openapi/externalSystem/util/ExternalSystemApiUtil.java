package com.intellij.openapi.externalSystem.util;

import com.intellij.openapi.module.Module;

public final class ExternalSystemApiUtil {
    private ExternalSystemApiUtil() {}

    public static String getExternalProjectPath(Module module) {
        return module.getExternalProjectPath();
    }
}
