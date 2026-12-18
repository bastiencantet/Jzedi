package com.intellij.xml.util;

public final class XmlStringUtil {
    private XmlStringUtil() {}

    public static String escapeString(String text) { return escapeString(text, false); }

    public static String escapeString(String text, boolean escapeWhitespace) {
        return escapeString(text, escapeWhitespace, true);
    }

    public static String escapeString(String text, boolean escapeWhitespace, boolean escapeNonBreakingSpace) {
        if (text == null) return null;
        var escaped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\t', '\r', '\n' -> {
                    if (escapeWhitespace) escaped.append("&#").append((int) c).append(';');
                    else escaped.append(c);
                }
                case '\u00a0' -> {
                    if (escapeNonBreakingSpace) escaped.append("&nbsp;");
                    else escaped.append(c);
                }
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }

    public static String wrapInHtml(CharSequence text) {
        return "<html>" + text + "</html>";
    }
}
