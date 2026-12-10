package com.intellij.xml.util;

public final class XmlStringUtil {
    private XmlStringUtil() {}

    public static String wrapInHtml(CharSequence text) {
        return "<html>" + text + "</html>";
    }
}
