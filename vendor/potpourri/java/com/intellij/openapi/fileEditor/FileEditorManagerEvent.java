package com.intellij.openapi.fileEditor;

import com.intellij.openapi.fileEditor.ex.FileEditorWithProvider;
import com.intellij.openapi.vfs.VirtualFile;

public final class FileEditorManagerEvent {
    private final FileEditorManager manager;
    private final VirtualFile oldFile, newFile;
    private final FileEditor oldEditor, newEditor;
    private final FileEditorProvider oldProvider, newProvider;

    public FileEditorManagerEvent(FileEditorManager manager, VirtualFile oldFile, FileEditor oldEditor,
                                  FileEditorProvider oldProvider, VirtualFile newFile, FileEditor newEditor,
                                  FileEditorProvider newProvider) {
        this.manager = manager;
        this.oldFile = oldFile;
        this.oldEditor = oldEditor;
        this.oldProvider = oldProvider;
        this.newFile = newFile;
        this.newEditor = newEditor;
        this.newProvider = newProvider;
    }

    public FileEditorManagerEvent(FileEditorManager manager, FileEditorWithProvider previous, FileEditorWithProvider next) {
        this(manager, previous == null ? null : previous.getFileEditor().getFile(),
                previous == null ? null : previous.getFileEditor(), previous == null ? null : previous.getProvider(),
                next == null ? null : next.getFileEditor().getFile(), next == null ? null : next.getFileEditor(),
                next == null ? null : next.getProvider());
    }

    public FileEditorManager getManager() { return manager; }
    public VirtualFile getOldFile() { return oldFile; }
    public FileEditor getOldEditor() { return oldEditor; }
    public FileEditorProvider getOldProvider() { return oldProvider; }
    public VirtualFile getNewFile() { return newFile; }
    public FileEditor getNewEditor() { return newEditor; }
    public FileEditorProvider getNewProvider() { return newProvider; }
}
