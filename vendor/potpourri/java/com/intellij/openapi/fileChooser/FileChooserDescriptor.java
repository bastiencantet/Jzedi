package com.intellij.openapi.fileChooser;

public class FileChooserDescriptor {
    private final boolean chooseFiles, chooseFolders, chooseMultiple;
    private String title;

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
    public String getTitle() { return title; }
    public void setTitle(String value) { title = value; }
    public FileChooserDescriptor withTitle(String value) { setTitle(value); return this; }
}
