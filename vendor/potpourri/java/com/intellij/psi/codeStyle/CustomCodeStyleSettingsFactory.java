package com.intellij.psi.codeStyle;

public interface CustomCodeStyleSettingsFactory {
    CustomCodeStyleSettings createCustomSettings(CodeStyleSettings settings);
}
