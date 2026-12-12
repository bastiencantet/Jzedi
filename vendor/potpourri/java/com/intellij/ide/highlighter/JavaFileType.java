package com.intellij.ide.highlighter;

import com.intellij.lang.Language;
import com.intellij.openapi.fileTypes.LanguageFileType;
import javax.swing.Icon;

public final class JavaFileType extends LanguageFileType {
    public static final JavaFileType INSTANCE = new JavaFileType();

    private JavaFileType() { super(Language.findLanguageByID("JAVA")); }
    public String getName() { return "JAVA"; }
    public String getDescription() { return "Java"; }
    public String getDefaultExtension() { return "java"; }
    public Icon getIcon() { return null; }
}
