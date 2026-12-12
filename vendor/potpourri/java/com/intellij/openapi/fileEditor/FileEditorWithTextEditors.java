package com.intellij.openapi.fileEditor;

import com.intellij.openapi.editor.Editor;
import java.util.List;

public interface FileEditorWithTextEditors extends FileEditor {
    List<? extends Editor> getEmbeddedEditors();
}
