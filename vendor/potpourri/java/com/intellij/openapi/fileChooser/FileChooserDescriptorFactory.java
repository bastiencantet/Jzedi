package com.intellij.openapi.fileChooser;

public final class FileChooserDescriptorFactory {
    private FileChooserDescriptorFactory() {}

    public static FileChooserDescriptor multiFiles() {
        return new FileChooserDescriptor(true, false, false, true);
    }

    public static FileChooserDescriptor createSingleLocalFileDescriptor() {
        return new FileChooserDescriptor(true, true, false, false);
    }

    public static FileChooserDescriptor createSingleFileDescriptor() {
        return createSingleLocalFileDescriptor();
    }

    public static FileChooserDescriptor createSingleFileDescriptor(com.intellij.openapi.fileTypes.FileType type) {
        return createSingleFileNoJarsDescriptor().withExtensionFilter(type);
    }

    public static FileChooserDescriptor createSingleFileDescriptor(String extension) {
        return createSingleFileNoJarsDescriptor().withExtensionFilter(extension);
    }

    public static FileChooserDescriptor createSingleFolderDescriptor() {
        return new FileChooserDescriptor(false, true, false, false, false, false);
    }

    public static FileChooserDescriptor createSingleFileNoJarsDescriptor() {
        return new FileChooserDescriptor(true, false, false, false, false, false);
    }
}
