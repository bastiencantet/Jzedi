package com.intellij.psi.templateLanguages;

import com.intellij.lang.Language;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.tree.IElementType;

public interface TemplateLanguageFileViewProvider extends FileViewProvider {
    @Override Language getBaseLanguage();
    Language getTemplateDataLanguage();

    default IElementType getContentElementType(Language language) {
        if (language == null) throw new IllegalArgumentException("Expected a content language");
        return null;
    }
}
