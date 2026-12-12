package com.intellij.lang;

public final class LanguageParserDefinitions extends LanguageExtension<ParserDefinition> {
    public static final LanguageParserDefinitions INSTANCE = new LanguageParserDefinitions();

    private LanguageParserDefinitions() { super("parserDefinition", ParserDefinition.class); }

    /** Inspect the declaration without initializing any plugin classes. */
    public String declaredClassName(Language language) { return declaredImplementation(language); }
}
