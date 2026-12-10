package com.intellij.openapi.fileEditor;

import java.util.List;

public interface FileEditorComposite {
    List<FileEditor> getAllEditors();
    List<FileEditorProvider> getAllProviders();
    boolean isPreview();
}
