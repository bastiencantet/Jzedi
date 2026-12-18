package com.intellij.psi.xml;

import com.intellij.psi.tree.IElementType;

public interface XmlToken extends XmlElement {
    IElementType getTokenType();
}
