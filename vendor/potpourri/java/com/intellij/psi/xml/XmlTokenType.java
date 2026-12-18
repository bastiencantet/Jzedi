package com.intellij.psi.xml;

import com.intellij.lang.xml.XMLLanguage;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;

public final class XmlTokenType {
    public static final XmlTokenType INSTANCE = new XmlTokenType();

    public static final IElementType XML_START_TAG_START = new IElementType("XML_START_TAG_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_END_TAG_START = new IElementType("XML_END_TAG_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_TAG_END = new IElementType("XML_TAG_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_EMPTY_ELEMENT_END = new IElementType("XML_EMPTY_ELEMENT_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_TAG_NAME = new IElementType("XML_TAG_NAME", XMLLanguage.INSTANCE);
    public static final IElementType XML_NAME = new IElementType("XML_NAME", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTRIBUTE_VALUE_TOKEN = new IElementType("XML_ATTRIBUTE_VALUE_TOKEN", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTRIBUTE_VALUE_START_DELIMITER = new IElementType("XML_ATTRIBUTE_VALUE_START_DELIMITER", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTRIBUTE_VALUE_END_DELIMITER = new IElementType("XML_ATTRIBUTE_VALUE_END_DELIMITER", XMLLanguage.INSTANCE);
    public static final IElementType XML_EQ = new IElementType("XML_EQ", XMLLanguage.INSTANCE);
    public static final IElementType XML_DATA_CHARACTERS = new IElementType("XML_DATA_CHARACTERS", XMLLanguage.INSTANCE);
    public static final IElementType XML_TAG_CHARACTERS = new IElementType("XML_TAG_CHARACTERS", XMLLanguage.INSTANCE);
    public static final IElementType XML_WHITE_SPACE = new IElementType("XML_WHITE_SPACE", XMLLanguage.INSTANCE);
    public static final IElementType XML_REAL_WHITE_SPACE = new IElementType("XML_REAL_WHITE_SPACE", XMLLanguage.INSTANCE);
    public static final IElementType XML_COMMENT_START = new IElementType("XML_COMMENT_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_COMMENT_END = new IElementType("XML_COMMENT_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_COMMENT_CHARACTERS = new IElementType("XML_COMMENT_CHARACTERS", XMLLanguage.INSTANCE);
    public static final IElementType XML_DECL_START = new IElementType("XML_DECL_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_DECL_END = new IElementType("XML_DECL_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_DOCTYPE_START = new IElementType("XML_DOCTYPE_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_DOCTYPE_END = new IElementType("XML_DOCTYPE_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_DOCTYPE_SYSTEM = new IElementType("XML_DOCTYPE_SYSTEM", XMLLanguage.INSTANCE);
    public static final IElementType XML_DOCTYPE_PUBLIC = new IElementType("XML_DOCTYPE_PUBLIC", XMLLanguage.INSTANCE);
    public static final IElementType XML_MARKUP_START = new IElementType("XML_MARKUP_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_MARKUP_END = new IElementType("XML_MARKUP_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_CDATA_START = new IElementType("XML_CDATA_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_SECTION_START = new IElementType("XML_CONDITIONAL_SECTION_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_INCLUDE = new IElementType("XML_CONDITIONAL_INCLUDE", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_IGNORE = new IElementType("XML_CONDITIONAL_IGNORE", XMLLanguage.INSTANCE);
    public static final IElementType XML_CDATA_END = new IElementType("XML_CDATA_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_SECTION_END = new IElementType("XML_CONDITIONAL_SECTION_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_ELEMENT_DECL_START = new IElementType("XML_ELEMENT_DECL_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_NOTATION_DECL_START = new IElementType("XML_NOTATION_DECL_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATTLIST_DECL_START = new IElementType("XML_ATTLIST_DECL_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_ENTITY_DECL_START = new IElementType("XML_ENTITY_DECL_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_PCDATA = new IElementType("XML_PCDATA", XMLLanguage.INSTANCE);
    public static final IElementType XML_LEFT_PAREN = new IElementType("XML_LEFT_PAREN", XMLLanguage.INSTANCE);
    public static final IElementType XML_RIGHT_PAREN = new IElementType("XML_RIGHT_PAREN", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONTENT_EMPTY = new IElementType("XML_CONTENT_EMPTY", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONTENT_ANY = new IElementType("XML_CONTENT_ANY", XMLLanguage.INSTANCE);
    public static final IElementType XML_QUESTION = new IElementType("XML_QUESTION", XMLLanguage.INSTANCE);
    public static final IElementType XML_STAR = new IElementType("XML_STAR", XMLLanguage.INSTANCE);
    public static final IElementType XML_PLUS = new IElementType("XML_PLUS", XMLLanguage.INSTANCE);
    public static final IElementType XML_BAR = new IElementType("XML_BAR", XMLLanguage.INSTANCE);
    public static final IElementType XML_COMMA = new IElementType("XML_COMMA", XMLLanguage.INSTANCE);
    public static final IElementType XML_AMP = new IElementType("XML_AMP", XMLLanguage.INSTANCE);
    public static final IElementType XML_SEMI = new IElementType("XML_SEMI", XMLLanguage.INSTANCE);
    public static final IElementType XML_PERCENT = new IElementType("XML_PERCENT", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATT_IMPLIED = new IElementType("XML_ATT_IMPLIED", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATT_REQUIRED = new IElementType("XML_ATT_REQUIRED", XMLLanguage.INSTANCE);
    public static final IElementType XML_ATT_FIXED = new IElementType("XML_ATT_FIXED", XMLLanguage.INSTANCE);
    public static final IElementType XML_ENTITY_REF_TOKEN = new IElementType("XML_ENTITY_REF_TOKEN", XMLLanguage.INSTANCE);
    public static final IElementType TAG_WHITE_SPACE = new IElementType("TAG_WHITE_SPACE", XMLLanguage.INSTANCE);
    public static final IElementType XML_PI_START = new IElementType("XML_PI_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_PI_END = new IElementType("XML_PI_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_PI_TARGET = new IElementType("XML_PI_TARGET", XMLLanguage.INSTANCE);
    public static final IElementType XML_CHAR_ENTITY_REF = new IElementType("XML_CHAR_ENTITY_REF", XMLLanguage.INSTANCE);
    public static final IElementType XML_BAD_CHARACTER = new IElementType("XML_BAD_CHARACTER", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_COMMENT_START = new IElementType("XML_CONDITIONAL_COMMENT_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_COMMENT_START_END = new IElementType("XML_CONDITIONAL_COMMENT_START_END", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_COMMENT_END_START = new IElementType("XML_CONDITIONAL_COMMENT_END_START", XMLLanguage.INSTANCE);
    public static final IElementType XML_CONDITIONAL_COMMENT_END = new IElementType("XML_CONDITIONAL_COMMENT_END", XMLLanguage.INSTANCE);

    public static final TokenSet COMMENTS = TokenSet.create(XML_COMMENT_START, XML_COMMENT_CHARACTERS, XML_COMMENT_END);
    public static final TokenSet WHITESPACES = TokenSet.create(XML_WHITE_SPACE, XML_REAL_WHITE_SPACE, TAG_WHITE_SPACE);

    private XmlTokenType() {}
}
