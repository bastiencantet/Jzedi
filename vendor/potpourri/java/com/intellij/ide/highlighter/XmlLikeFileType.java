package com.intellij.ide.highlighter;

import com.intellij.lang.Language;
import com.intellij.openapi.fileTypes.LanguageFileType;

/** Common file type identity for XML-like languages. */
public abstract class XmlLikeFileType extends LanguageFileType {
    protected XmlLikeFileType(Language language) {
        super(language);
    }
}
