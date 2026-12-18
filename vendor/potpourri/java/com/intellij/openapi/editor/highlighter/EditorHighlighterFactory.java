package com.intellij.openapi.editor.highlighter;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;
import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class EditorHighlighterFactory {
    public static final Companion Companion = new Companion(null);

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public EditorHighlighterFactory getInstance() { return EditorHighlighterFactory.getInstance(); }
    }

    public static final EditorHighlighterFactory getInstance() {
        return ApplicationManager.getApplication().getService(BuiltIn.class);
    }

    public abstract EditorHighlighter createEditorHighlighter(SyntaxHighlighter highlighter, EditorColorsScheme scheme);
    public abstract EditorHighlighter createEditorHighlighter(FileType type, EditorColorsScheme scheme, Project project);
    public abstract EditorHighlighter createEditorHighlighter(Project project, FileType type);
    public abstract EditorHighlighter createEditorHighlighter(VirtualFile file, EditorColorsScheme scheme, Project project);
    public abstract EditorHighlighter createEditorHighlighter(Project project, VirtualFile file);
    public abstract EditorHighlighter createEditorHighlighter(Project project, String fileName);
    public abstract EditorHighlighter createEditorHighlighter(EditorColorsScheme scheme, String fileName, Project project);

    private static final class BuiltIn extends EditorHighlighterFactory {
        private static EditorColorsScheme defaultScheme() { return EditorColorsManager.getInstance().getGlobalScheme(); }

        @Override public EditorHighlighter createEditorHighlighter(SyntaxHighlighter highlighter, EditorColorsScheme scheme) {
            return new LexerEditorHighlighter(highlighter == null ? new com.intellij.openapi.fileTypes.PlainSyntaxHighlighter() : highlighter,
                    Objects.requireNonNull(scheme));
        }

        @Override public EditorHighlighter createEditorHighlighter(FileType type, EditorColorsScheme scheme, Project project) {
            return createEditorHighlighter(SyntaxHighlighterFactory.getSyntaxHighlighter(type, project, null), scheme);
        }

        @Override public EditorHighlighter createEditorHighlighter(Project project, FileType type) {
            return createEditorHighlighter(type, defaultScheme(), project);
        }

        @Override public EditorHighlighter createEditorHighlighter(VirtualFile file, EditorColorsScheme scheme, Project project) {
            return createEditorHighlighter(SyntaxHighlighterFactory.getSyntaxHighlighter(file.getFileType(), project, file), scheme);
        }

        @Override public EditorHighlighter createEditorHighlighter(Project project, VirtualFile file) {
            return createEditorHighlighter(file, defaultScheme(), project);
        }

        @Override public EditorHighlighter createEditorHighlighter(Project project, String fileName) {
            return createEditorHighlighter(defaultScheme(), fileName, project);
        }

        @Override public EditorHighlighter createEditorHighlighter(EditorColorsScheme scheme, String fileName, Project project) {
            return createEditorHighlighter(FileTypeManager.getInstance().getFileTypeByFileName(fileName), scheme, project);
        }
    }
}
