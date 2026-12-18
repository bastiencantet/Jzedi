package com.intellij.psi.xml;

import com.intellij.psi.PsiElement;

public interface XmlDoctype extends XmlElement {
    XmlElement getNameElement();
    String getDtdUri();
    PsiElement getDtdUrlElement();
    XmlMarkupDecl getMarkupDecl();
    String getPublicId();
    String getSystemId();
}
