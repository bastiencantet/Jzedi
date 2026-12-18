package com.intellij.json;

import com.intellij.icons.AllIcons;
import com.intellij.lang.Language;
import com.intellij.openapi.fileTypes.LanguageFileType;
import javax.swing.Icon;

public class JsonFileType extends LanguageFileType {
    public static final JsonFileType INSTANCE = new JsonFileType();

    protected JsonFileType(Language language, boolean secondary) { super(language, secondary); }
    private JsonFileType() { this(Language.findLanguageByID("JSON"), false); }
    @Override public String getName() { return "JSON"; }
    @Override public String getDescription() { return "JSON"; }
    @Override public String getDefaultExtension() { return "json"; }
    @Override public Icon getIcon() { return AllIcons.FileTypes.Json; }
}
