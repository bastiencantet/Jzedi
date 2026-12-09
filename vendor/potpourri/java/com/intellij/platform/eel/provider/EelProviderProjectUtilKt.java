package com.intellij.platform.eel.provider;

import com.intellij.openapi.project.Project;
import com.intellij.platform.eel.EelDescriptor;

/** Jzedi only passes trusted local projects to the window host. */
public final class EelProviderProjectUtilKt {
    private enum Local implements EelDescriptor { INSTANCE }
    public static EelDescriptor getEelDescriptor(Project project) {
        java.util.Objects.requireNonNull(project);
        return Local.INSTANCE;
    }
}
