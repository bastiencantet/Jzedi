package org.jetbrains.yaml;

import com.intellij.openapi.fileTypes.LanguageFileType;
import javax.swing.Icon;

public final class YAMLFileType extends LanguageFileType {
    public static final YAMLFileType YML = new YAMLFileType();
    public static final String DEFAULT_EXTENSION = "yml";

    private YAMLFileType() { super(YAMLLanguage.INSTANCE); }
    public String getName() { return "YAML"; }
    public String getDescription() { return "YAML"; }
    public String getDefaultExtension() { return DEFAULT_EXTENSION; }
    public Icon getIcon() { return null; }
}
