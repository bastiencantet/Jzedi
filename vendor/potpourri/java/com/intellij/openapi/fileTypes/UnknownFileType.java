package com.intellij.openapi.fileTypes;

public final class UnknownFileType implements FileType {
    public static final FileType INSTANCE = new UnknownFileType();
    private UnknownFileType() {}
    public String getName() { return "UNKNOWN"; }
    public String getDescription() { return "Unknown file type"; }
    public String getDefaultExtension() { return ""; }
    public javax.swing.Icon getIcon() { return null; }
    public boolean isBinary() { return true; }
    public boolean isReadOnly() { return true; }
}
