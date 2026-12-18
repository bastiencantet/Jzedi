package com.intellij.psi.xml;

import com.intellij.lang.xml.XMLLanguage;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.IFileElementType;

public final class XmlElementType {
    public static final XmlElementType INSTANCE = new XmlElementType();

    public static final IElementType XML_DOCUMENT = new IElementType("XML_DOCUMENT", XMLLanguage.INSTANCE);
    public static final IElementType XML_PROLOG = new IElementType("XML_PROLOG", XMLLanguage.INSTANCE);
    public static final IElementType XML_DECL = new IElementType("XML_DECL", XMLLanguage.INSTANCE);
    public static final IElementType XML_DOCTYPE = new IElementType("XML_DOCTYPE", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTRIBUTE = new IElementType("XML_ATTRIBUTE", XMLLanguage.INSTANCE);
    public static final IElementType XML_COMMENT = new IElementType("XML_COMMENT", XMLLanguage.INSTANCE);
    public static final IElementType XML_TAG = new IElementType("XML_TAG", XMLLanguage.INSTANCE);
    public static final IElementType XML_ELEMENT_DECL = new IElementType("XML_ELEMENT_DECL", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_SECTION = new IElementType("XML_CONDITIONAL_SECTION", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTLIST_DECL = new IElementType("XML_ATTLIST_DECL", XMLLanguage.INSTANCE);
    public static final IElementType XML_NOTATION_DECL = new IElementType("XML_NOTATION_DECL", XMLLanguage.INSTANCE);
    public static final IElementType XML_ENTITY_DECL = new IElementType("XML_ENTITY_DECL", XMLLanguage.INSTANCE);
    public static final IElementType XML_ELEMENT_CONTENT_SPEC = new IElementType("XML_ELEMENT_CONTENT_SPEC", XMLLanguage.INSTANCE);
    public static final IElementType XML_ELEMENT_CONTENT_GROUP = new IElementType("XML_ELEMENT_CONTENT_GROUP", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTRIBUTE_DECL = new IElementType("XML_ATTRIBUTE_DECL", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTRIBUTE_VALUE = new IElementType("XML_ATTRIBUTE_VALUE", XMLLanguage.INSTANCE);
    public static final IElementType XML_ENTITY_REF = new IElementType("XML_ENTITY_REF", XMLLanguage.INSTANCE);
    public static final IElementType XML_ENUMERATED_TYPE = new IElementType("XML_ENUMERATED_TYPE", XMLLanguage.INSTANCE);
    public static final IElementType XML_PROCESSING_INSTRUCTION = new IElementType("XML_PROCESSING_INSTRUCTION", XMLLanguage.INSTANCE);
    public static final IElementType XML_CDATA = new IElementType("XML_CDATA", XMLLanguage.INSTANCE);
    public static final IElementType HTML_DOCUMENT = new IElementType("HTML_DOCUMENT", XMLLanguage.INSTANCE);
    public static final IElementType HTML_TAG = new IElementType("HTML_TAG", XMLLanguage.INSTANCE);
    public static final IFileElementType HTML_FILE = new IFileElementType("HTML_FILE", XMLLanguage.INSTANCE);
    public static final IElementType HTML_EMBEDDED_CONTENT = new IElementType("HTML_EMBEDDED_CONTENT", XMLLanguage.INSTANCE);
    public static final IElementType HTML_RAW_TEXT = new IElementType("HTML_RAW_TEXT", XMLLanguage.INSTANCE);
    public static final IElementType XML_TEXT = new IElementType("XML_TEXT", XMLLanguage.INSTANCE);
    public static final IFileElementType XML_FILE = new IFileElementType("XML_FILE", XMLLanguage.INSTANCE);
    public static final IElementType XHTML_FILE = new IElementType("XHTML_FILE", XMLLanguage.INSTANCE);
    public static final IFileElementType DTD_FILE = new IFileElementType("DTD_FILE", XMLLanguage.INSTANCE);
    public static final IElementType XML_MARKUP_DECL = new IElementType("XML_MARKUP_DECL", XMLLanguage.INSTANCE);

    private XmlElementType() {}
}
