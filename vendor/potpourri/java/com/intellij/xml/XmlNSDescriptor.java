package com.intellij.xml;

import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.psi.meta.PsiMetaData;
import com.intellij.psi.xml.XmlDocument;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;

public interface XmlNSDescriptor extends PsiMetaData, PossiblyDumbAware {
    XmlElementDescriptor getElementDescriptor(XmlTag tag);
    XmlElementDescriptor[] getRootElementsDescriptors(XmlDocument document);
    default XmlElementDescriptor[] getAllElementsDescriptors(XmlDocument document) { return getRootElementsDescriptors(document); }
    XmlFile getDescriptorFile();
}
