package com.intellij.psi.xml;

import com.intellij.model.psi.PsiExternalReferenceHost;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiNamedElement;
import com.intellij.xml.XmlAttributeDescriptor;

public interface XmlAttribute extends XmlElement, PsiNamedElement, PsiExternalReferenceHost {
    XmlAttribute[] EMPTY_ARRAY = new XmlAttribute[0];

    @Override String getName();
    String getLocalName();
    XmlElement getNameElement();
    String getNamespace();
    String getNamespacePrefix();
    @Override XmlTag getParent();
    String getValue();
    String getDisplayValue();
    int physicalToDisplay(int offset);
    int displayToPhysical(int offset);
    TextRange getValueTextRange();
    boolean isNamespaceDeclaration();
    XmlAttributeDescriptor getDescriptor();
    XmlAttributeValue getValueElement();
    void setValue(String value);
}
