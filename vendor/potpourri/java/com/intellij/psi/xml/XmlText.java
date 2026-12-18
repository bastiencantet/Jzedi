package com.intellij.psi.xml;

public interface XmlText extends XmlTagChild {
    XmlText[] EMPTY_ARRAY = new XmlText[0];

    @Override String getText();
    String getValue();
    void setValue(String text);
    XmlElement insertAtOffset(XmlElement element, int displayOffset);
    void insertText(String text, int displayOffset);
    void removeText(int displayStart, int displayEnd);
    int physicalToDisplay(int offset);
    int displayToPhysical(int offset);
    XmlText split(int displayOffset);
}
