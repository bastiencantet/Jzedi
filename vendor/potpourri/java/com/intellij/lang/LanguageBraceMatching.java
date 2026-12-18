package com.intellij.lang;

public final class LanguageBraceMatching extends LanguageExtension<PairedBraceMatcher> {
    public static final LanguageBraceMatching INSTANCE = new LanguageBraceMatching();
    private LanguageBraceMatching() { super("com.intellij.lang.braceMatcher"); }
}
