package com.intellij.psi.tree;

import com.intellij.lang.Language;

public class IFileElementType extends ILazyParseableElementType {
    public IFileElementType(Language language) { this("FILE", language); }
    public IFileElementType(String name, Language language) { this(name, language, true); }
    public IFileElementType(String name, Language language, boolean register) {
        super(name, language, register);
    }
}
