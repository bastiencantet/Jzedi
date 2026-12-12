package com.intellij.lang;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.project.Project;
import java.util.Objects;

/** Creates bounded syntax trees for the parser and lexer declared by the current loader. */
public abstract class PsiBuilderFactory {
    private static final PsiBuilderFactory INSTANCE = new PsiBuilderFactory() {
        @Override public PsiBuilder createBuilder(Project project, ASTNode root, Lexer lexer,
                                                   Language language, CharSequence text) {
            var definition = LanguageParserDefinitions.INSTANCE.forLanguage(language);
            if (definition == null) throw new UnsupportedOperationException("No parser for " + language.getID());
            if (root == null || root.getPsi() == null || root.getPsi().getProject() != project)
                throw new IllegalArgumentException("Expected a root from the requested project");
            if (root.getTextLength() != text.length() || !root.getText().contentEquals(text))
                throw new IllegalArgumentException("Builder text differs from the requested PSI revision");
            return new TokenTreeBuilder(project, root, definition,
                    lexer != null ? lexer : definition.createLexer(project), text);
        }

        @Override public PsiBuilder createBuilder(ParserDefinition definition, Lexer lexer, CharSequence text) {
            return new TokenTreeBuilder(null, null, Objects.requireNonNull(definition), lexer, text);
        }
    };

    public static PsiBuilderFactory getInstance() { return INSTANCE; }

    public PsiBuilder createBuilder(Project project, ASTNode root) {
        return createBuilder(project, null, root);
    }
    public PsiBuilder createBuilder(Project project, Lexer lexer, ASTNode root) {
        return createBuilder(project, root, lexer, root.getElementType().getLanguage(), root.getChars());
    }
    public abstract PsiBuilder createBuilder(Project project, ASTNode root, Lexer lexer, Language language,
                                              CharSequence text);
    public abstract PsiBuilder createBuilder(ParserDefinition definition, Lexer lexer, CharSequence text);
}
