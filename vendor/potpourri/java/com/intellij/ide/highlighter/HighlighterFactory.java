package com.intellij.ide.highlighter;

import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public final class HighlighterFactory {
    private HighlighterFactory() {}

    public static EditorHighlighter createHighlighter(SyntaxHighlighter highlighter, EditorColorsScheme scheme) {
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(highlighter, scheme);
    }
    public static EditorHighlighter createHighlighter(Project project, String name) {
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(project, name);
    }
    public static EditorHighlighter createHighlighter(Project project, VirtualFile file) {
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(project, file);
    }
    public static EditorHighlighter createHighlighter(Project project, FileType type) {
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(project, type);
    }
    public static EditorHighlighter createHighlighter(EditorColorsScheme scheme, String name, Project project) {
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(scheme, name, project);
    }
    public static EditorHighlighter createHighlighter(FileType type, EditorColorsScheme scheme, Project project) {
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(type, scheme, project);
    }
    public static EditorHighlighter createHighlighter(VirtualFile file, EditorColorsScheme scheme, Project project) {
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(file, scheme, project);
    }
}
