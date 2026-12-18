package com.intellij.psi.xml;

import com.intellij.openapi.util.TextRange;

public interface XmlTagValue {
    XmlTagChild[] getChildren();
    XmlText[] getTextElements();
    String getText();
    TextRange getTextRange();
    String getTrimmedText();
    void setText(String text);
    void setEscapedText(String text);
    boolean hasCDATA();
}
