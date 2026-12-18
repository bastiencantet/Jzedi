package com.intellij.psi.xml;

import com.intellij.psi.meta.PsiMetaOwner;
import com.intellij.xml.XmlNSDescriptor;

public interface XmlDocument extends XmlElement, PsiMetaOwner {
    XmlProlog getProlog();
    XmlTag getRootTag();
    XmlNSDescriptor getRootTagNSDescriptor();
    XmlNSDescriptor getDefaultNSDescriptor(String namespace, boolean strict);
}
