package com.intellij.openapi.fileEditor;

import com.intellij.openapi.fileEditor.ex.FileEditorWithProvider;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.messages.Topic;
import java.util.EventListener;
import java.util.List;

public interface FileEditorManagerListener extends EventListener {
    Topic<FileEditorManagerListener> FILE_EDITOR_MANAGER = new Topic<>(FileEditorManagerListener.class);

    default void fileOpenedSync(FileEditorManager source, VirtualFile file,
                                Pair<FileEditor[], FileEditorProvider[]> entries) {}
    default void fileOpenedSync(FileEditorManager source, VirtualFile file, List<FileEditorWithProvider> entries) {
        fileOpenedSync(source, file, Pair.create(
                entries.stream().map(FileEditorWithProvider::getFileEditor).toArray(FileEditor[]::new),
                entries.stream().map(FileEditorWithProvider::getProvider).toArray(FileEditorProvider[]::new)));
    }
    default void fileOpened(FileEditorManager source, VirtualFile file) {}
    default void fileClosed(FileEditorManager source, VirtualFile file) {}
    default void selectionChanged(FileEditorManagerEvent event) {}
}
