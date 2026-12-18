package com.intellij.psi.xml;

import com.intellij.psi.FileResolveScopeProvider;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;

public interface XmlFile extends PsiFile, XmlElement, FileResolveScopeProvider {
    XmlFile[] EMPTY_ARRAY = new XmlFile[0];

    XmlDocument getDocument();
    XmlTag getRootTag();

    @Override default GlobalSearchScope getFileResolveScope() { return getResolveScope(); }
    @Override default boolean ignoreReferencedElementAccessibility() { return false; }
}
