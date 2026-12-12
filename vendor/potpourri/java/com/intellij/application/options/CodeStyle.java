package com.intellij.application.options;

import com.intellij.openapi.project.Project;
import com.intellij.psi.codeStyle.CodeStyleSettings;

public final class CodeStyle {
    private static final CodeStyleSettings DEFAULT = new CodeStyleSettings();

    private CodeStyle() {}

    public static CodeStyleSettings getSettings(Project project) {
        return project.getService(CodeStyleSettings.class);
    }

    public static CodeStyleSettings getDefaultSettings() { return DEFAULT; }
}
