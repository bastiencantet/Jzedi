package com.intellij.openapi.fileTypes;

public final class PlainTextFileType extends LanguageFileType implements PlainTextLikeFileType {
    public static final PlainTextFileType INSTANCE = new PlainTextFileType();

    private PlainTextFileType() { super(PlainTextLanguage.INSTANCE); }
    @Override public String getName() { return "PLAIN_TEXT"; }
    @Override public String getDescription() { return "Plain text"; }
    @Override public String getDefaultExtension() { return "txt"; }
    @Override public javax.swing.Icon getIcon() { return null; }
}
