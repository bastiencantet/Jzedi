package com.intellij.lang;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.project.Project;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IFileElementType;
import com.intellij.psi.tree.TokenSet;

public interface ParserDefinition {
    Lexer createLexer(Project project);
    PsiParser createParser(Project project);
    IFileElementType getFileNodeType();
    default TokenSet getWhitespaceTokens() { return TokenSet.create(TokenType.WHITE_SPACE); }
    TokenSet getCommentTokens();
    TokenSet getStringLiteralElements();
    PsiElement createElement(ASTNode node);
    PsiFile createFile(FileViewProvider provider);

    enum SpaceRequirements { MAY, MUST, MUST_NOT, MUST_LINE_BREAK }

    default SpaceRequirements spaceExistenceTypeBetweenTokens(ASTNode left, ASTNode right) {
        return spaceExistanceTypeBetweenTokens(left, right);
    }

    default SpaceRequirements spaceExistanceTypeBetweenTokens(ASTNode left, ASTNode right) {
        return SpaceRequirements.MAY;
    }

    default ASTNode reparseSpace(ASTNode node, CharSequence text) { return null; }
}
