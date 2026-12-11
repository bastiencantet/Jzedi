package com.github.weisj.jsvg.parser;

import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLStreamException;

/** Compile-only signature for the verified desktop runtime. */
public interface XMLInput {
    XMLEventReader createReader() throws XMLStreamException;
}
