package com.intellij.openapi.fileChooser;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

public class FileChooserDescriptor {
    private final boolean chooseFiles, chooseFolders, chooseMultiple;
    private String title;
    private String description;
    private String extensionSuffix;
    private FileType fileType;
    private Condition<? super VirtualFile> filter = Condition.TRUE;

    public FileChooserDescriptor(boolean files, boolean folders, boolean jarFiles, boolean contents,
                                 boolean archivesAsFiles, boolean multiple) {
        this(files, folders, contents, multiple);
    }

    public FileChooserDescriptor(boolean files, boolean folders, boolean contents, boolean multiple) {
        chooseFiles = files;
        chooseFolders = folders;
        chooseMultiple = multiple;
    }

    public FileChooserDescriptor(FileChooserDescriptor source) {
        this(source.isChooseFiles(), source.isChooseFolders(), false, source.isChooseMultiple());
        title = source.getTitle();
        description = source.getDescription();
        extensionSuffix = source.extensionSuffix;
        fileType = source.fileType;
        filter = source.filter;
    }

    public boolean isChooseFiles() { return chooseFiles; }
    public boolean isChooseFolders() { return chooseFolders; }
    public boolean isChooseMultiple() { return chooseMultiple; }
    public FileChooserDescriptor withFileFilter(Condition<? super VirtualFile> value) {
        filter = value;
        return this;
    }
    public FileChooserDescriptor withExtensionFilter(String extension) {
        extensionSuffix = "." + Objects.requireNonNull(extension, "extension");
        return this;
    }
    public FileChooserDescriptor withExtensionFilter(FileType type) {
        fileType = Objects.requireNonNull(type, "type");
        return this;
    }
    public boolean isFileVisible(VirtualFile file, boolean showHiddenFiles) {
        return file != null && file.isValid() && (showHiddenFiles || !file.getName().startsWith("."))
                && (file.isDirectory() || isFileSelectable(file));
    }

    public boolean isFileSelectable(VirtualFile file) {
        if (file == null) return false;
        if (file.isDirectory()) return chooseFolders && filter.value(file);
        return chooseFiles && hasExtension(file.getName())
                && (fileType == null || FileTypeRegistry.getInstance().isFileOfType(file, fileType))
                && filter.value(file);
    }
    private boolean hasExtension(String name) {
        return extensionSuffix == null || name.regionMatches(true, name.length() - extensionSuffix.length(),
                extensionSuffix, 0, extensionSuffix.length());
    }
    public void validateSelectedFiles(VirtualFile[] files) throws Exception {}

    public String getDescription() { return description; }
    public void setDescription(String value) { description = value; }
    public FileChooserDescriptor withDescription(String value) { setDescription(value); return this; }

    public String getTitle() { return title; }
    public void setTitle(String value) { title = value; }
    public FileChooserDescriptor withTitle(String value) { setTitle(value); return this; }
}
