package com.intellij.openapi.startup;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;

@FunctionalInterface
public interface StartupActivity {
    Companion Companion = new Companion();
    void runActivity(Project project);

    interface DumbAware extends StartupActivity, com.intellij.openapi.project.DumbAware {}
    interface Background extends StartupActivity, com.intellij.openapi.project.DumbAware {}
    interface RequiredForSmartMode { void runActivity(Project project); }

    final class Companion {
        private final ExtensionPointName<Object> point = ExtensionPointName.create("com.intellij.postStartupActivity");
        private Companion() {}
        public ExtensionPointName<Object> getPOST_STARTUP_ACTIVITY() { return point; }
    }
}
