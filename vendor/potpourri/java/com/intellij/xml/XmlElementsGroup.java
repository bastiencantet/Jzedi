package com.intellij.xml;

import java.util.List;

public interface XmlElementsGroup {
    enum Type { SEQUENCE, CHOICE, ALL, GROUP, LEAF }

    int getMinOccurs();
    int getMaxOccurs();
    Type getGroupType();
    XmlElementsGroup getParentGroup();
    List<XmlElementsGroup> getSubGroups();
    XmlElementDescriptor getLeafDescriptor();
}
