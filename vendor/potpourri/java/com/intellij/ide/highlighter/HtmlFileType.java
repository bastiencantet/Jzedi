package com.intellij.ide.highlighter;

import com.intellij.lang.Language;
import com.intellij.util.PlatformIcons;

import javax.swing.Icon;

public class HtmlFileType extends XmlLikeFileType {
    public static final String DOT_DEFAULT_EXTENSION = ".html";
    public static final HtmlFileType INSTANCE = new HtmlFileType();

    private HtmlFileType() {
        this(Language.findLanguageByID("HTML"));
    }

    protected HtmlFileType(Language language) {
        super(language);
    }

    @Override public String getName() { return "HTML"; }
    @Override public String getDescription() { return "HTML"; }
    @Override public String getDefaultExtension() { return "html"; }
    @Override public Icon getIcon() { return PlatformIcons.FILE_ICON; }
}
