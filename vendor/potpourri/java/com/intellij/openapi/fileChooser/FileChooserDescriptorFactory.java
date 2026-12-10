package com.intellij.openapi.fileChooser;

public final class FileChooserDescriptorFactory {
    private FileChooserDescriptorFactory() {}

    public static FileChooserDescriptor createSingleFolderDescriptor() {
        return new FileChooserDescriptor(false, true, false, false, false, false);
    }

    public static FileChooserDescriptor createSingleFileNoJarsDescriptor() {
        return new FileChooserDescriptor(true, false, false, false, false, false);
    }
}
