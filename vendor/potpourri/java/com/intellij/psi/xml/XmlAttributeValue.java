package com.intellij.psi.xml;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiLiteralValue;

public interface XmlAttributeValue extends XmlElement, PsiLiteralValue, XmlNamedReferenceHost {
    @Override String getValue();
    TextRange getValueTextRange();
    @Override default String getHostName() {
        return getParent() instanceof XmlAttribute attribute ? attribute.getLocalName() : null;
    }
}
