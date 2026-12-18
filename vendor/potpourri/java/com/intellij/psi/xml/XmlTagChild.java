package com.intellij.psi.xml;

import com.intellij.psi.PsiElement;

public interface XmlTagChild extends XmlElement {
    XmlTagChild[] EMPTY_ARRAY = new XmlTagChild[0];

    default XmlTag getParentTag() { return getParent() instanceof XmlTag tag ? tag : null; }

    default XmlTagChild getNextSiblingInTag() {
        for (PsiElement peer = getNextSibling(); peer != null; peer = peer.getNextSibling())
            if (peer instanceof XmlTagChild child) return child;
        return null;
    }

    default XmlTagChild getPrevSiblingInTag() {
        for (PsiElement peer = getPrevSibling(); peer != null; peer = peer.getPrevSibling())
            if (peer instanceof XmlTagChild child) return child;
        return null;
    }
}
