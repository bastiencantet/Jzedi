package com.intellij.xml.util;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.xml.XmlChildRole;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlToken;
import com.intellij.psi.xml.XmlTokenType;

public final class XmlTagUtil {
    public XmlTagUtil() {}

    public static String getCDATAQuote(String text) {
        if (text == null || text.isEmpty()) return text;
        if (Character.isWhitespace(text.charAt(0)) || Character.isWhitespace(text.charAt(text.length() - 1))
                || text.indexOf('\n') >= 0) return cdata(text);
        return getInlineQuote(text);
    }

    public static String getInlineQuote(String text) {
        if (text == null || text.indexOf('<') < 0 && text.indexOf('>') < 0 && text.indexOf('&') < 0) return text;
        return cdata(text);
    }

    private static String cdata(String text) { return "<![CDATA[" + text.replace("]]>", "]]]]><![CDATA[>") + "]]>"; }

    public static CharSequence composeTagText(String name, String body) {
        return body == null || body.isEmpty() ? "<" + name + " />" : "<" + name + ">" + getCDATAQuote(body) + "</" + name + ">";
    }

    public static String[] getCharacterEntityNames() { return new String[]{"amp", "apos", "gt", "lt", "quot"}; }
    public static char getCharacterByEntityName(String name) {
        return switch (name) {
            case "amp" -> '&';
            case "apos" -> '\'';
            case "gt" -> '>';
            case "lt" -> '<';
            case "quot" -> '"';
            default -> 0;
        };
    }

    public static XmlToken getStartTagNameElement(XmlTag tag) {
        var node = XmlChildRole.START_TAG_NAME_FINDER.findChild(tag.getNode());
        return node != null && node.getPsi() instanceof XmlToken token ? token : null;
    }

    public static XmlToken getEndTagNameElement(XmlTag tag) {
        var node = XmlChildRole.CLOSING_TAG_NAME_FINDER.findChild(tag.getNode());
        return node != null && node.getPsi() instanceof XmlToken token ? token : null;
    }

    public static TextRange getTrimmedValueRange(XmlTag tag) {
        var value = tag.getValue();
        String text = value.getText();
        String trimmed = text.trim();
        int relative = value.getTextRange().getStartOffset() - tag.getTextRange().getStartOffset() + text.indexOf(trimmed);
        return TextRange.from(relative, trimmed.length());
    }

    public static TextRange getStartTagRange(XmlTag tag) {
        if (tag.getNode() == null) return null;
        var start = XmlChildRole.START_TAG_START_FINDER.findChild(tag.getNode());
        var end = XmlChildRole.START_TAG_END_FINDER.findChild(tag.getNode());
        return start == null || end == null ? null
                : new TextRange(start.getStartOffset(), end.getTextRange().getEndOffset());
    }

    public static TextRange getEndTagRange(XmlTag tag) {
        var start = XmlChildRole.CLOSING_TAG_START_FINDER.findChild(tag.getNode());
        if (start == null) return null;
        for (var child = start.getTreeNext(); child != null; child = child.getTreeNext())
            if (child.getElementType() == XmlTokenType.XML_TAG_END)
                return new TextRange(start.getStartOffset(), child.getTextRange().getEndOffset());
        return null;
    }
}
