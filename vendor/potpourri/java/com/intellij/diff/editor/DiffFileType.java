package com.intellij.diff.editor;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileTypes.FileType;
import javax.swing.Icon;

public final class DiffFileType implements FileType {
    public static final Companion Companion = new Companion();
    private static final FileType INSTANCE = new DiffFileType();

    public static final class Companion {
        private Companion() {}
        public FileType getINSTANCE() { return INSTANCE; }
    }

    private DiffFileType() {}
    @Override public String getName() { return "DIFF"; }
    @Override public String getDescription() { return "Diff"; }
    @Override public String getDefaultExtension() { return ""; }
    @Override public Icon getIcon() { return AllIcons.Actions.Diff; }
    @Override public boolean isBinary() { return true; }
    @Override public boolean isReadOnly() { return true; }
}
