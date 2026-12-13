package com.intellij.ide.highlighter;

import com.intellij.lang.Language;
import com.intellij.util.PlatformIcons;

import javax.swing.Icon;

public final class XmlFileType extends XmlLikeFileType {
    public static final XmlFileType INSTANCE = new XmlFileType();

    private XmlFileType() {
        super(Language.findLanguageByID("XML"));
    }

    @Override public String getName() { return "XML"; }
    @Override public String getDescription() { return "XML"; }
    @Override public String getDefaultExtension() { return "xml"; }
    @Override public Icon getIcon() { return PlatformIcons.FILE_ICON; }
}
