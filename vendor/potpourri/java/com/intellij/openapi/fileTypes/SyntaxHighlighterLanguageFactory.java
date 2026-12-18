package com.intellij.openapi.fileTypes;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageExtension;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.KeyedLazyInstance;
import java.util.List;

public final class SyntaxHighlighterLanguageFactory extends LanguageExtension<SyntaxHighlighterFactory> {
    private static final String POINT = "com.intellij.lang.syntaxHighlighterFactory";
    public static final ExtensionPointName<KeyedLazyInstance<SyntaxHighlighterFactory>> EP_NAME = ExtensionPointName.create(POINT);
    private static final LanguageExtension<SyntaxHighlighter> DIRECT = new LanguageExtension<>("com.intellij.lang.syntaxHighlighter");
    private static final SyntaxHighlighterFactory PLAIN = new FixedFactory(new PlainSyntaxHighlighter());

    SyntaxHighlighterLanguageFactory() { super(POINT); }

    @Override public SyntaxHighlighterFactory forLanguage(Language language) {
        var factory = super.forLanguage(language);
        if (factory != null) return factory;
        var direct = DIRECT.forLanguage(language);
        return direct == null ? PLAIN : new FixedFactory(direct);
    }

    @Override public List<SyntaxHighlighterFactory> allForLanguage(Language language) {
        var factories = super.allForLanguage(language);
        if (!factories.isEmpty()) return factories;
        var direct = DIRECT.forLanguage(language);
        return direct == null ? List.of() : List.of(new FixedFactory(direct));
    }

    private static final class FixedFactory extends SyntaxHighlighterFactory {
        private final SyntaxHighlighter highlighter;
        FixedFactory(SyntaxHighlighter highlighter) { this.highlighter = highlighter; }
        @Override public SyntaxHighlighter getSyntaxHighlighter(Project project, VirtualFile file) { return highlighter; }
    }
}
