package com.intellij.xml;

import com.intellij.psi.meta.PsiMetaData;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlTag;

public interface XmlElementDescriptor extends PsiMetaData {
    XmlElementDescriptor[] EMPTY_ARRAY = new XmlElementDescriptor[0];
    int CONTENT_TYPE_UNKNOWN = -1;
    int CONTENT_TYPE_EMPTY = 0;
    int CONTENT_TYPE_ANY = 1;
    int CONTENT_TYPE_CHILDREN = 2;
    int CONTENT_TYPE_MIXED = 3;

    String getQualifiedName();
    String getDefaultName();
    XmlElementDescriptor[] getElementsDescriptors(XmlTag context);
    XmlElementDescriptor getElementDescriptor(XmlTag child, XmlTag context);
    XmlAttributeDescriptor[] getAttributesDescriptors(XmlTag context);
    XmlAttributeDescriptor getAttributeDescriptor(String name, XmlTag context);
    XmlAttributeDescriptor getAttributeDescriptor(XmlAttribute attribute);
    XmlNSDescriptor getNSDescriptor();
    XmlElementsGroup getTopGroup();
    int getContentType();
    String getDefaultValue();
}
