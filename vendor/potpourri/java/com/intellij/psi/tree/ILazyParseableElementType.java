package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.psi.PsiElement;

public class ILazyParseableElementType extends IElementType implements ILazyParseableElementTypeBase {
    public ILazyParseableElementType(String name) { this(name, null); }
    public ILazyParseableElementType(String name, Language language) { this(name, language, true); }
    public ILazyParseableElementType(String name, Language language, boolean register) {
        super(name, language, register);
    }

    @Override public ASTNode parseContents(ASTNode chameleon) {
        return doParseContents(chameleon, chameleon.getPsi());
    }

    protected ASTNode doParseContents(ASTNode chameleon, PsiElement context) {
        var language = getLanguageForParser(context);
        var definition = com.intellij.lang.LanguageParserDefinitions.INSTANCE.forLanguage(language);
        if (definition == null) throw new UnsupportedOperationException("No parser for " + language.getID());
        var project = context.getProject();
        var builder = com.intellij.lang.PsiBuilderFactory.getInstance().createBuilder(
                project, chameleon, definition.createLexer(project), language, chameleon.getChars());
        var node = definition.createParser(project).parse(this, builder);
        if (node == null || node.getElementType() != this)
            throw new IllegalStateException("The parser did not return the requested root");
        return node.getFirstChildNode();
    }

    protected Language getLanguageForParser(PsiElement context) {
        return getLanguage();
    }
}
