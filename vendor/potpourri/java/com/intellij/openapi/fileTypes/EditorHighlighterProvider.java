package com.intellij.openapi.fileTypes;

import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public interface EditorHighlighterProvider {
    EditorHighlighter getEditorHighlighter(Project project, FileType type, VirtualFile file, EditorColorsScheme scheme);
}
