package com.intellij.psi.xml;

import com.intellij.lang.ASTNode;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.RoleFinder;

import static com.intellij.psi.xml.XmlElementType.XML_ATTRIBUTE_VALUE;
import static com.intellij.psi.xml.XmlTokenType.*;

public interface XmlChildRole {
    public static final RoleFinder START_TAG_NAME_FINDER = parent -> tagNameAfter(parent, XML_START_TAG_START);
    public static final RoleFinder CLOSING_TAG_NAME_FINDER = parent -> tagNameAfter(parent, XML_END_TAG_START);
    public static final RoleFinder ATTRIBUTE_VALUE_FINDER = parent -> find(parent, XML_ATTRIBUTE_VALUE);
    public static final RoleFinder CLOSING_TAG_START_FINDER = parent -> find(parent, XML_END_TAG_START);
    public static final RoleFinder EMPTY_TAG_END_FINDER = parent -> find(parent, XML_EMPTY_ELEMENT_END);
    public static final RoleFinder ATTRIBUTE_NAME_FINDER = parent -> find(parent, XML_NAME);
    public static final RoleFinder ATTRIBUTE_VALUE_VALUE_FINDER = parent -> find(parent, XML_ATTRIBUTE_VALUE_TOKEN);
    public static final RoleFinder START_TAG_START_FINDER = parent -> find(parent, XML_START_TAG_START);
    public static final RoleFinder START_TAG_END_FINDER = parent -> {
        for (var child = parent.getFirstChildNode(); child != null; child = child.getTreeNext()) {
            var type = child.getElementType();
            if (type == XML_END_TAG_START) return null;
            if (type == XML_TAG_END || type == XML_EMPTY_ELEMENT_END) return child;
        }
        return null;
    };

    private static ASTNode find(ASTNode parent, IElementType type) {
        if (parent == null) return null;
        return parent.findChildByType(type);
    }

    private static ASTNode tagNameAfter(ASTNode parent, IElementType marker) {
        var start = find(parent, marker);
        if (start == null) return null;
        var name = start.getTreeNext();
        if (name == null) return null;
        var type = name.getElementType();
        return type == XML_NAME || type == XML_TAG_NAME ? name : null;
    }
}
