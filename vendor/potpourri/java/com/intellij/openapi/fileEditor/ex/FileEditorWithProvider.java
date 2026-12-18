package com.intellij.openapi.fileEditor.ex;

import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorProvider;
import java.util.Objects;

public record FileEditorWithProvider(FileEditor fileEditor, FileEditorProvider provider) {
    public FileEditorWithProvider {
        Objects.requireNonNull(fileEditor);
        Objects.requireNonNull(provider);
    }

    public FileEditor getFileEditor() { return fileEditor; }
    public FileEditorProvider getProvider() { return provider; }
    public FileEditor component1() { return fileEditor; }
    public FileEditorProvider component2() { return provider; }
    public FileEditorWithProvider copy(FileEditor editor, FileEditorProvider type) {
        return new FileEditorWithProvider(editor, type);
    }
    public static FileEditorWithProvider copy$default(FileEditorWithProvider original, FileEditor editor,
                                                       FileEditorProvider type, int mask, Object marker) {
        return original.copy((mask & 1) == 0 ? editor : original.fileEditor, (mask & 2) == 0 ? type : original.provider);
    }
}
