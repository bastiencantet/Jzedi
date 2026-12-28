package com.intellij.openapi.util;

import java.io.StringReader;
import java.util.ArrayDeque;
import javax.xml.stream.*;
import org.jdom.Element;
import org.jdom.JDOMException;

public final class JDOMUtil {
    private static final int LIMIT = 1 << 20;
    private JDOMUtil() {}

    public static String write(Element element) {
        var out = new StringBuilder();
        append(element, out, 0);
        return out.toString();
    }

    private static void append(Element element, StringBuilder out, int depth) {
        if (depth >= 32) throw new IllegalArgumentException("Settings tree too deep");
        out.append('<').append(element.getName());
        element.getAttributes().forEach(attribute -> {
            String key = attribute.getName(), value = attribute.getValue();
            if (value.length() > LIMIT) throw new IllegalArgumentException("Settings value too large");
            out.append(' ').append(key).append("=\"");
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '&' -> out.append("&amp;");
                    case '<' -> out.append("&lt;");
                    case '>' -> out.append("&gt;");
                    case '"' -> out.append("&quot;");
                    case '\r' -> out.append("&#13;");
                    case '\n' -> out.append("&#10;");
                    case '\t' -> out.append("&#9;");
                    default -> {
                        if (c < 32) throw new IllegalArgumentException("Invalid XML character");
                        out.append(c);
                    }
                }
            }
            out.append('"');
            if (out.length() > LIMIT) throw new IllegalArgumentException("Settings XML too large");
        });
        if (element.getChildren().isEmpty()) out.append(" />");
        else {
            out.append('>');
            for (Element child : element.getChildren()) append(child, out, depth + 1);
            out.append("</").append(element.getName()).append('>');
        }
        if (out.length() > LIMIT) throw new IllegalArgumentException("Settings XML too large");
    }

    public static Element load(CharSequence xml) throws JDOMException {
        if (xml.length() > LIMIT) throw new JDOMException("Settings XML too large");
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var stack = new ArrayDeque<Element>();
        Element root = null;
        int nodes = 0;
        try {
            var reader = factory.createXMLStreamReader(new StringReader(xml.toString()));
            try {
                while (reader.hasNext()) {
                    switch (reader.next()) {
                        case XMLStreamConstants.START_ELEMENT -> {
                            if (++nodes > 4096 || stack.size() >= 32 || reader.getNamespaceURI() != null)
                                throw new JDOMException("Unsupported settings tree");
                            var element = new Element(reader.getLocalName());
                            for (int i = 0; i < reader.getAttributeCount(); i++) {
                                if (reader.getAttributeNamespace(i) != null)
                                    throw new JDOMException("Unsupported settings namespace");
                                element.setAttribute(reader.getAttributeLocalName(i), reader.getAttributeValue(i));
                            }
                            if (stack.isEmpty()) root = element;
                            else stack.peek().addContent(element);
                            stack.push(element);
                        }
                        case XMLStreamConstants.END_ELEMENT -> stack.pop();
                        case XMLStreamConstants.DTD, XMLStreamConstants.ENTITY_REFERENCE ->
                            throw new JDOMException("Unsupported settings XML declaration");
                        case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                            if (!reader.isWhiteSpace()) throw new JDOMException("Only settings attributes are supported");
                        }
                    }
                }
            } finally { reader.close(); }
        } catch (XMLStreamException | IllegalArgumentException error) {
            throw new JDOMException("Invalid settings XML", error);
        }
        if (root == null) throw new JDOMException("Missing settings root");
        return root;
    }
}
