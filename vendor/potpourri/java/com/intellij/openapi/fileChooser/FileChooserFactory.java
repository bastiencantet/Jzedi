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

    public FileSaverDialog createSaveFileDialog(FileSaverDescriptor descriptor, Project project) {
        return new HostedFileSaverDialog(descriptor, project, null);
    }

    public FileSaverDialog createSaveFileDialog(FileSaverDescriptor descriptor, Component parent) {
        return new HostedFileSaverDialog(descriptor, null, parent);
    }

    public abstract FileChooserDialog createFileChooser(FileChooserDescriptor descriptor, Project project,
                                                        Component parent);
}
