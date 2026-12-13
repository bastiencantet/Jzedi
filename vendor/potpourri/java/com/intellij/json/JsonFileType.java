package com.intellij.json;

import com.intellij.icons.AllIcons;
import com.intellij.lang.Language;
import com.intellij.openapi.fileTypes.LanguageFileType;
import javax.swing.Icon;

public final class JsonFileType extends LanguageFileType {
    public static final JsonFileType INSTANCE = new JsonFileType();

    private JsonFileType() { super(Language.findLanguageByID("JSON")); }
    @Override public String getName() { return "JSON"; }
    @Override public String getDescription() { return "JSON"; }
    @Override public String getDefaultExtension() { return "json"; }
    @Override public Icon getIcon() { return AllIcons.FileTypes.Json; }
}
