package com.intellij.lang;

import com.intellij.formatting.FormattingModelBuilder;
import com.intellij.psi.PsiElement;

public final class LanguageFormatting extends LanguageExtension<FormattingModelBuilder> {
    public static final LanguageFormatting INSTANCE = new LanguageFormatting();
    private LanguageFormatting() { super("com.intellij.lang.formatter"); }
    public FormattingModelBuilder forContext(PsiElement element) { return forContext(element.getLanguage(), element); }
    public FormattingModelBuilder forContext(Language language, PsiElement element) { return forLanguage(language); }
    public boolean isAutoFormatAllowed(PsiElement element) { return element.isValid() && forContext(element) != null; }
}
