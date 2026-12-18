package com.intellij.xml;

import com.intellij.psi.PsiElement;
import com.intellij.psi.meta.PsiMetaData;
import com.intellij.psi.xml.XmlElement;
import com.intellij.util.ArrayFactory;
import java.util.Collection;
import java.util.List;

public interface XmlAttributeDescriptor extends PsiMetaData {
    XmlAttributeDescriptor[] EMPTY = new XmlAttributeDescriptor[0];
    ArrayFactory<XmlAttributeDescriptor> ARRAY_FACTORY = XmlAttributeDescriptor[]::new;

    boolean isRequired();
    boolean isFixed();
    boolean hasIdType();
    boolean hasIdRefType();
    String getDefaultValue();
    boolean isEnumerated();
    String[] getEnumeratedValues();
    String validateValue(XmlElement context, String value);

    default Collection<PsiElement> getDeclarations() {
        var declaration = getDeclaration();
        return declaration == null ? List.of() : List.of(declaration);
    }
}
