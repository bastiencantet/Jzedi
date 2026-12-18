package com.intellij.openapi.util;

import org.jdom.Element;

public interface JDOMExternalizable {
    void readExternal(Element element) throws InvalidDataException;
    void writeExternal(Element element) throws WriteExternalException;
}
