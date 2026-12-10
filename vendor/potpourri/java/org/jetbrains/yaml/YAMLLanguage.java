package org.jetbrains.yaml;

import com.intellij.lang.Language;

public final class YAMLLanguage extends Language {
    public static final YAMLLanguage INSTANCE = new YAMLLanguage();

    private YAMLLanguage() {
        super("yaml", "application/x-yaml", "application/yaml", "text/yaml", "text/x-yaml");
    }

    @Override public String getDisplayName() { return "YAML"; }
}
