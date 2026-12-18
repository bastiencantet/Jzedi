package com.intellij.psi.codeStyle;

import com.intellij.lang.Language;
import com.intellij.openapi.extensions.ExtensionPointName;

public abstract class CodeStyleSettingsProvider implements CustomCodeStyleSettingsFactory {
    public static final ExtensionPointName<CodeStyleSettingsProvider> EXTENSION_POINT_NAME =
            new ExtensionPointName<>("com.intellij.codeStyleSettingsProvider", CodeStyleSettingsProvider.class);

    @Override public CustomCodeStyleSettings createCustomSettings(CodeStyleSettings settings) { return null; }
    public Language getLanguage() { return null; }
    public String getConfigurableDisplayName() { return null; }
    public boolean hasSettingsPage() { return getConfigurableDisplayName() != null; }
}
