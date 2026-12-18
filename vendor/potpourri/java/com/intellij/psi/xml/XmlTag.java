package com.intellij.psi.xml;

import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.meta.PsiMetaOwner;
import com.intellij.xml.XmlElementDescriptor;
import com.intellij.xml.XmlNSDescriptor;
import java.util.Map;

public interface XmlTag extends XmlElement, PsiNamedElement, PsiMetaOwner, XmlTagChild, XmlNamedReferenceHost {
    XmlTag[] EMPTY = new XmlTag[0];

    @Override String getName();
    String getNamespace();
    String getLocalName();
    XmlElementDescriptor getDescriptor();
    XmlAttribute[] getAttributes();
    XmlAttribute getAttribute(String name, String namespace);
    XmlAttribute getAttribute(String name);
    String getAttributeValue(String name, String namespace);
    String getAttributeValue(String name);
    XmlAttribute setAttribute(String name, String namespace, String value);
    XmlAttribute setAttribute(String name, String value);
    XmlTag createChildTag(String localName, String namespace, String body, boolean enforceNamespacesDeep);
    XmlTag addSubTag(XmlTag tag, boolean first);
    XmlTag[] getSubTags();
    XmlTag[] findSubTags(String name);
    XmlTag[] findSubTags(String name, String namespace);
    XmlTag findFirstSubTag(String name);
    String getNamespacePrefix();
    String getNamespaceByPrefix(String prefix);
    String getPrefixByNamespace(String namespace);
    String[] knownNamespaces();
    boolean hasNamespaceDeclarations();
    Map<String, String> getLocalNamespaceDeclarations();
    XmlTagValue getValue();
    XmlNSDescriptor getNSDescriptor(String namespace, boolean strict);
    boolean isEmpty();
    void collapseIfEmpty();
    String getSubTagText(String name);
    default boolean isCaseSensitive() { return true; }
    default String getRealNs(String namespace) { return namespace; }
    @Override default String getHostName() { return getLocalName(); }
}
