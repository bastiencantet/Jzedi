package com.intellij.psi.templateLanguages;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageParserDefinitions;
import com.intellij.lexer.Lexer;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.IFileElementType;
import com.intellij.psi.tree.ILeafElementType;
import com.intellij.psi.tree.TokenSet;

/**
 * Template file metadata, base lexer lookup and outer-language leaf construction.
 * Parsing uses the ordinary file parser and does not splice mixed-language subtrees.
 */
public class TemplateDataElementType extends IFileElementType implements ITemplateDataElementType {
    private final IElementType myTemplateElementType;
    final IElementType myOuterElementType;

    public TemplateDataElementType(String name, Language language, IElementType data, IElementType outer) {
        super(validateTypes(name, data, outer), language);
        myTemplateElementType = data;
        myOuterElementType = outer;
    }

    private static String validateTypes(String name, IElementType data, IElementType outer) {
        if (data == null || outer == null) throw new IllegalArgumentException("Expected template and outer token types");
        return name;
    }

    protected Language getTemplateFileLanguage(TemplateLanguageFileViewProvider provider) {
        return provider.getTemplateDataLanguage();
    }

    protected Lexer createBaseLexer(TemplateLanguageFileViewProvider provider) {
        Language base = provider.getBaseLanguage();
        var definition = LanguageParserDefinitions.INSTANCE.forLanguage(base);
        if (definition == null) throw new UnsupportedOperationException("No parser for " + base.getID());
        return definition.createLexer(provider.getManager().getProject());
    }

    protected TokenSet getTemplateDataInsertionTokens() {
        return TokenSet.EMPTY;
    }

    protected boolean isInsertionToken(IElementType type, CharSequence text) {
        if (text == null) throw new IllegalArgumentException("Expected insertion token text");
        return false;
    }

    protected OuterLanguageElementImpl createOuterLanguageElement(CharSequence text, IElementType type) {
        if (text == null || type == null) throw new IllegalArgumentException("Expected outer token and text");
        if (type instanceof ILeafElementType factory
                && factory.createLeafNode(text) instanceof OuterLanguageElementImpl element) {
            return element;
        }
        return new OuterLanguageElementImpl(type, text);
    }
}
