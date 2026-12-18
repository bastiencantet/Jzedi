package potpourri;

import com.intellij.openapi.util.TextRange;
import java.util.ArrayList;
import java.util.List;

/** A source parser for XML PSI. DTDs and entity declarations remain lexical content. */
final class XmlTreeParser {
    static final int MAX_TEXT = 1_048_576;
    private static final int MAX_DEPTH = 256;

    sealed interface Part permits Tag, Attribute, Raw {
        int start();
        int end();
    }

    record Tag(int start, int end, TextRange name, List<Part> header, TextRange startDelimiter,
               boolean selfClosing, List<Part> body, Closing closing) implements Part {}
    record Closing(int start, int end, TextRange name, TextRange delimiter) {}
    record Attribute(int start, int end, TextRange name, TextRange equalsSign, Value value) implements Part {}
    record Value(int start, int end, TextRange content, char quote, boolean closed) {}
    record Raw(Kind kind, int start, int end, TextRange content, TextRange name) implements Part {}
    enum Kind { TEXT, SPACE, COMMENT, CDATA, DOCTYPE, DECLARATION, INSTRUCTION, ERROR }

    private final String text;
    private int offset;

    XmlTreeParser(String text) {
        if (text.length() > MAX_TEXT) throw new IllegalArgumentException("XML source exceeds the snapshot size limit");
        this.text = text;
    }

    List<Part> parse() {
        var result = new ArrayList<Part>();
        while (offset < text.length()) {
            if (text.startsWith("</", offset)) {
                int start = offset;
                var closing = close();
                result.add(new Raw(Kind.ERROR, start, closing.end(), null, null));
            } else result.add(part(0));
        }
        return result;
    }

    private Part part(int depth) {
        int start = offset;
        if (text.charAt(offset) != '<') {
            do { offset++; } while (offset < text.length() && text.charAt(offset) != '<');
            return new Raw(Kind.TEXT, start, offset, new TextRange(start, offset), null);
        }
        if (text.startsWith("<!--", start)) return enclosed(Kind.COMMENT, 4, "-->");
        if (text.startsWith("<![CDATA[", start)) return enclosed(Kind.CDATA, 9, "]]>");
        if (text.startsWith("<!DOCTYPE", start) && start + 9 < text.length() && whitespace(text.charAt(start + 9)))
            return doctype();
        if (text.startsWith("<?", start)) {
            var name = nameAt(start + 2);
            var form = enclosed(name.substring(text).equals("xml") ? Kind.DECLARATION : Kind.INSTRUCTION, 2, "?>");
            return new Raw(form.kind(), start, form.end(), form.content(), name);
        }
        var name = nameAt(start + 1);
        if (!name.isEmpty() && qName(name.substring(text))) return tag(name, depth);
        offset++;
        return new Raw(Kind.ERROR, start, offset, null, null);
    }

    private Tag tag(TextRange name, int depth) {
        if (depth >= MAX_DEPTH) throw new IllegalArgumentException("XML nesting exceeds the snapshot depth limit");
        int start = offset;
        offset = name.getEndOffset();
        var header = new ArrayList<Part>();
        TextRange delimiter = null;
        boolean selfClosing = false;
        while (offset < text.length() && text.charAt(offset) != '<') {
            if (text.startsWith("/>", offset)) {
                delimiter = new TextRange(offset, offset + 2);
                offset += 2;
                selfClosing = true;
                break;
            }
            if (text.charAt(offset) == '>') {
                delimiter = new TextRange(offset, offset + 1);
                offset++;
                break;
            }
            if (whitespace(text.charAt(offset))) {
                int from = offset;
                offset = skipWhitespace(offset);
                header.add(new Raw(Kind.SPACE, from, offset, null, null));
                continue;
            }
            var attribute = nameAt(offset);
            if (!attribute.isEmpty() && qName(attribute.substring(text))) {
                header.add(attribute(attribute));
            } else {
                header.add(new Raw(Kind.ERROR, offset, offset + 1, null, null));
                offset++;
            }
        }
        var body = new ArrayList<Part>();
        Closing closing = null;
        if (!selfClosing && delimiter != null) {
            String tagName = name.substring(text);
            while (offset < text.length()) {
                if (text.startsWith("</", offset)) {
                    var closeName = nameAt(offset + 2);
                    if (tagName.equals(closeName.substring(text))) closing = close();
                    break;
                }
                body.add(part(depth + 1));
            }
        }
        return new Tag(start, offset, name, header, delimiter, selfClosing, body, closing);
    }

    private Attribute attribute(TextRange name) {
        offset = name.getEndOffset();
        int eq = skipWhitespace(offset);
        if (eq == text.length() || text.charAt(eq) != '=')
            return new Attribute(name.getStartOffset(), offset, name, null, null);
        offset = skipWhitespace(eq + 1);
        int start = offset;
        Value value = null;
        if (offset < text.length() && text.charAt(offset) != '>' && text.charAt(offset) != '<'
                && !text.startsWith("/>", offset)) {
            char marker = text.charAt(offset);
            if (marker == '"' || marker == '\'') {
                int innerStart = ++offset;
                while (offset < text.length() && text.charAt(offset) != marker && text.charAt(offset) != '<') offset++;
                var inner = new TextRange(innerStart, offset);
                boolean closed = offset < text.length() && text.charAt(offset) == marker;
                if (closed) offset++;
                value = new Value(start, offset, inner, marker, closed);
            } else {
                while (offset < text.length() && !whitespace(text.charAt(offset))
                        && text.charAt(offset) != '>' && text.charAt(offset) != '<' && !text.startsWith("/>", offset)) offset++;
                value = new Value(start, offset, new TextRange(start, offset), '\0', false);
            }
        }
        return new Attribute(name.getStartOffset(), offset, name, new TextRange(eq, eq + 1), value);
    }

    private Closing close() {
        int start = offset;
        var name = nameAt(offset + 2);
        offset = name.getEndOffset();
        while (offset < text.length() && text.charAt(offset) != '>' && text.charAt(offset) != '<') offset++;
        TextRange delimiter = null;
        if (offset < text.length() && text.charAt(offset) == '>') {
            delimiter = new TextRange(offset, offset + 1);
            offset++;
        }
        return new Closing(start, offset, name, delimiter);
    }

    private Raw enclosed(Kind kind, int opening, String closing) {
        int start = offset;
        int contentStart = offset + opening;
        int endMarker = text.indexOf(closing, contentStart);
        int contentEnd = endMarker < 0 ? text.length() : endMarker;
        offset = endMarker < 0 ? text.length() : endMarker + closing.length();
        return new Raw(kind, start, offset, new TextRange(contentStart, contentEnd), null);
    }

    private Raw doctype() {
        int start = offset;
        offset = skipWhitespace(offset + 9);
        var name = nameAt(offset);
        offset = name.getEndOffset();
        int brackets = 0;
        char quote = '\0';
        while (offset < text.length()) {
            if (quote == 0 && text.startsWith("<!--", offset)) {
                enclosed(Kind.COMMENT, 4, "-->");
                continue;
            }
            char c = text.charAt(offset++);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') quote = c;
            else if (c == '[') brackets++;
            else if (c == ']' && brackets > 0) brackets--;
            else if (c == '>' && brackets == 0) break;
        }
        return new Raw(Kind.DOCTYPE, start, offset, null, name);
    }

    private int skipWhitespace(int index) {
        while (index < text.length() && whitespace(text.charAt(index))) index++;
        return index;
    }

    private TextRange nameAt(int from) {
        int to = from;
        if (from < text.length() && nameStart(text.codePointAt(from))) {
            to += Character.charCount(text.codePointAt(to));
            while (to < text.length() && namePart(text.codePointAt(to))) to += Character.charCount(text.codePointAt(to));
        }
        return new TextRange(from, to);
    }

    static boolean whitespace(char c) { return c == ' ' || c == '\n' || c == '\r' || c == '\t'; }

    static boolean qName(String name) {
        if (name.isEmpty() || !nameStart(name.codePointAt(0)) || name.charAt(0) == ':') return false;
        boolean prefix = false;
        for (int i = 0; i < name.length();) {
            int cp = name.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == ':') {
                if (prefix || i == name.length() || !nameStart(name.codePointAt(i))) return false;
                prefix = true;
            } else if (!namePart(cp)) return false;
        }
        return true;
    }

    private static boolean nameStart(int c) {
        return c == ':' || c == '_' || c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z'
                || c >= 0xC0 && c <= 0xD6 || c >= 0xD8 && c <= 0xF6 || c >= 0xF8 && c <= 0x2FF
                || c >= 0x370 && c <= 0x37D || c >= 0x37F && c <= 0x1FFF || c >= 0x200C && c <= 0x200D
                || c >= 0x2070 && c <= 0x218F || c >= 0x2C00 && c <= 0x2FEF || c >= 0x3001 && c <= 0xD7FF
                || c >= 0xF900 && c <= 0xFDCF || c >= 0xFDF0 && c <= 0xFFFD || c >= 0x10000 && c <= 0xEFFFF;
    }

    private static boolean namePart(int c) {
        return nameStart(c) || c == '-' || c == '.' || c >= '0' && c <= '9' || c == 0xB7
                || c >= 0x300 && c <= 0x36F || c >= 0x203F && c <= 0x2040;
    }
}
