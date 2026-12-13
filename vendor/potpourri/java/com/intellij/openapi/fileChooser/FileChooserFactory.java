package com.intellij.openapi.fileChooser;

import com.intellij.openapi.fileChooser.ex.FileChooserDialogImpl;
import com.intellij.openapi.project.Project;
import java.awt.Component;

public abstract class FileChooserFactory {
    private static final FileChooserFactory INSTANCE = new FileChooserFactory() {
        @Override public FileChooserDialog createFileChooser(FileChooserDescriptor descriptor, Project project,
                                                             Component parent) {
            return new FileChooserDialogImpl(descriptor, parent, project);
        }
    };

    public static FileChooserFactory getInstance() { return INSTANCE; }

    public abstract FileChooserDialog createFileChooser(FileChooserDescriptor descriptor, Project project,
                                                        Component parent);
}
