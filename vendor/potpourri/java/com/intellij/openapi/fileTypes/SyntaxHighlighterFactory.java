package com.intellij.openapi.fileTypes;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public abstract class SyntaxHighlighterFactory {
    public static final SyntaxHighlighterLanguageFactory LANGUAGE_FACTORY = new SyntaxHighlighterLanguageFactory();

    public static SyntaxHighlighterLanguageFactory getLanguageFactory() { return LANGUAGE_FACTORY; }

    public static SyntaxHighlighter getSyntaxHighlighter(Language language, Project project, VirtualFile file) {
        return LANGUAGE_FACTORY.forLanguage(language).getSyntaxHighlighter(project, file);
    }

    public static SyntaxHighlighter getSyntaxHighlighter(FileType type, Project project, VirtualFile file) {
        return type instanceof LanguageFileType languageType
                ? getSyntaxHighlighter(languageType.getLanguage(), project, file)
                : SyntaxHighlighter.PROVIDER.create(type, project, file);
    }

    public abstract SyntaxHighlighter getSyntaxHighlighter(Project project, VirtualFile file);
}
