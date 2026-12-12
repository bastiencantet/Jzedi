package com.intellij.openapi.fileEditor;

public interface FileEditorState {
    FileEditorState INSTANCE = (other, level) -> true;

    boolean canBeMergedWith(FileEditorState other, FileEditorStateLevel level);
}
