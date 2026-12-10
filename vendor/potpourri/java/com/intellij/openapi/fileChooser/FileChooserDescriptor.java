package com.intellij.openapi.fileChooser;

import com.intellij.openapi.util.Condition;
import com.intellij.openapi.vfs.VirtualFile;

public class FileChooserDescriptor {
    private final boolean chooseFiles, chooseFolders, chooseMultiple;
    private String title;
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

    public boolean isChooseFiles() { return chooseFiles; }
    public boolean isChooseFolders() { return chooseFolders; }
    public boolean isChooseMultiple() { return chooseMultiple; }
    public FileChooserDescriptor withFileFilter(Condition<? super VirtualFile> value) {
        filter = value;
        return this;
    }
    public boolean isFileSelectable(VirtualFile file) {
        return (file.isDirectory() ? chooseFolders : chooseFiles) && filter.value(file);
    }
    public String getTitle() { return title; }
    public void setTitle(String value) { title = value; }
    public FileChooserDescriptor withTitle(String value) { setTitle(value); return this; }
}
