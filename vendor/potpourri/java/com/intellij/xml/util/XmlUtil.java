package com.intellij.xml.util;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.search.PsiElementProcessor;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.xml.XmlElement;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlToken;
import java.util.ArrayDeque;
import java.util.StringTokenizer;
import potpourri.XmlCharacterData;

public final class XmlUtil {
    public static final String XML_SCHEMA_URI = "http://www.w3.org/2001/XMLSchema";
    public static final String XML_SCHEMA_INSTANCE_URI = "http://www.w3.org/2001/XMLSchema-instance";
    public static final String XML_NAMESPACE_URI = "http://www.w3.org/XML/1998/namespace";
    public static final String XINCLUDE_URI = "http://www.w3.org/2001/XInclude";
    public static final String XHTML_URI = "http://www.w3.org/1999/xhtml";
    public static final String EMPTY_URI = "";
    public static final String SCHEMA_LOCATION_ATT = "schemaLocation";
    public static final String NO_NAMESPACE_SCHEMA_LOCATION_ATT = "noNamespaceSchemaLocation";

    private XmlUtil() {}

    /** Returns the declared location as text without opening any referenced schema. */
    public static String getSchemaLocation(XmlTag context, String namespace) {
        for (XmlTag tag = context; tag != null; tag = tag.getParentTag()) {
            String location = tag.getAttributeValue(SCHEMA_LOCATION_ATT, XML_SCHEMA_INSTANCE_URI);
            if (location == null) continue;
            var pairs = new StringTokenizer(location);
            while (pairs.hasMoreTokens()) {
                String candidate = pairs.nextToken();
                if (!pairs.hasMoreTokens()) break;
                String value = pairs.nextToken();
                if (candidate.equals(namespace)) return value;
            }
        }
        return namespace;
    }

    public static String findNamespacePrefixByURI(XmlFile file, String namespace) {
        var tag = file.getRootTag();
        if (tag == null) return null;
        for (var entry : tag.getLocalNamespaceDeclarations().entrySet()) {
            if (entry.getValue().equals(namespace)) return entry.getKey();
        }
        return null;
    }

    public static boolean isXmlToken(PsiElement element, IElementType type) {
        return element instanceof XmlToken token && token.getTokenType() == type;
    }

    public static XmlToken getTokenOfType(PsiElement parent, IElementType type) {
        for (var child : parent.getChildren()) if (isXmlToken(child, type)) return (XmlToken) child;
        return null;
    }

    public static char getCharFromEntityRef(String reference) {
        if (!reference.startsWith("&") || !reference.endsWith(";")) return '\0';
        String value = XmlCharacterData.decodeEntity(reference.substring(1, reference.length() - 1));
        return value == null ? 0 : value.charAt(0);
    }

    public static String escape(String text) { return StringUtil.escapeXmlEntities(text); }
    public static String unescape(String text) { return XmlCharacterData.decode(text); }

    public static boolean processXmlElements(XmlElement root, PsiElementProcessor<? super PsiElement> processor, boolean deep) {
        return processor.execute(root) && (!deep || processXmlElementChildren(root, processor, true));
    }

    public static boolean processXmlElementChildren(XmlElement parent, PsiElementProcessor<? super PsiElement> processor, boolean deep) {
        var pending = new ArrayDeque<PsiElement>();
        pushChildren(parent, pending);
        while (!pending.isEmpty()) {
            var child = pending.pop();
            if (!processor.execute(child)) return false;
            if (deep) pushChildren(child, pending);
        }
        return true;
    }

    private static void pushChildren(PsiElement element, ArrayDeque<PsiElement> pending) {
        var children = element.getChildren();
        for (int i = children.length - 1; i >= 0; i--) pending.push(children[i]);
    }
}
