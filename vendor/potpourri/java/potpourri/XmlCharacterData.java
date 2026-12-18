package potpourri;

import java.util.Objects;

/** Maps source positions to display positions without expanding declared entities. */
public final class XmlCharacterData {
    private final String decoded;
    private final int[] physicalToDisplay;
    private final int[] displayToPhysical;

    private XmlCharacterData(String decoded, int[] physicalToDisplay, int[] displayToPhysical) {
        this.decoded = decoded;
        this.physicalToDisplay = physicalToDisplay;
        this.displayToPhysical = displayToPhysical;
    }

    static XmlCharacterData read(String source, int contentStart, int contentEnd, boolean literal) {
        var value = new StringBuilder(contentEnd - contentStart);
        var displayPositions = new int[source.length() + 1];
        var physicalPositions = new int[contentEnd - contentStart + 1];
        for (int position = contentStart; position < contentEnd;) {
            int display = value.length();
            int end = position + 1;
            String resolved = null;
            if (!literal && source.charAt(position) == '&') {
                int entityEnd = entityEnd(source, position, contentEnd);
                if (entityEnd > position) {
                    resolved = decodeEntity(source.substring(position + 1, entityEnd - 1));
                    if (resolved != null) end = entityEnd;
                }
            }
            if (resolved == null) value.append(source.charAt(position));
            else value.append(resolved);
            java.util.Arrays.fill(displayPositions, position, end, display);
            java.util.Arrays.fill(physicalPositions, display, value.length(), position);
            position = end;
        }
        java.util.Arrays.fill(displayPositions, contentEnd, displayPositions.length, value.length());
        physicalPositions[value.length()] = contentEnd;
        return new XmlCharacterData(value.toString(), displayPositions, physicalPositions);
    }

    static int entityEnd(String source, int start, int end) {
        for (int i = start + 1; i < end && i - start <= 256; i++) {
            char c = source.charAt(i);
            if (c == ';') return i > start + 1 ? i + 1 : start;
            if (!Character.isLetterOrDigit(c) && c != '#' && c != '_' && c != ':' && c != '-' && c != '.') break;
        }
        return start;
    }

    public static String decodeEntity(String name) {
        return switch (name) {
            case "amp" -> "&";
            case "lt" -> "<";
            case "gt" -> ">";
            case "apos" -> "'";
            case "quot" -> "\"";
            default -> decodeNumeric(name);
        };
    }

    private static String decodeNumeric(String name) {
        if (!name.startsWith("#")) return null;
        int base = name.startsWith("#x") ? 16 : 10;
        int start = base == 16 ? 2 : 1;
        if (start == name.length()) return null;
        int codePoint = 0;
        for (int i = start; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c > 127) return null;
            int digit = Character.digit(c, base);
            if (digit < 0 || codePoint > (0x10FFFF - digit) / base) return null;
            codePoint = codePoint * base + digit;
        }
        if (!validXmlCharacter(codePoint)) return null;
        return new String(Character.toChars(codePoint));
    }

    private static boolean validXmlCharacter(int codePoint) {
        return codePoint == 9 || codePoint == 10 || codePoint == 13 || codePoint >= 0x20 && codePoint <= 0xD7FF
                || codePoint >= 0xE000 && codePoint <= 0xFFFD || codePoint >= 0x10000 && codePoint <= 0x10FFFF;
    }

    static String escape(String text, char quote) {
        Objects.requireNonNull(text);
        var result = new StringBuilder(text.length());
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (!validXmlCharacter(c)) throw new IllegalArgumentException("Invalid XML character U+" + Integer.toHexString(c));
            if (c == '&') result.append("&amp;");
            else if (c == '<') result.append("&lt;");
            else if (c == '>') result.append("&gt;");
            else if (c == '"' && quote == '"') result.append("&quot;");
            else if (c == '\'' && quote == '\'') result.append("&apos;");
            else if (quote != 0 && (c == 9 || c == 10 || c == 13)) result.append("&#").append(c).append(';');
            else result.appendCodePoint(c);
        }
        return result.toString();
    }

    public static String decode(String text) {
        return text.indexOf('&') < 0 ? text : read(text, 0, text.length(), false).value();
    }

    String value() { return decoded; }
    int toDisplay(int offset) { return physicalToDisplay[Objects.checkIndex(offset, physicalToDisplay.length)]; }
    int toPhysical(int offset) {
        return displayToPhysical[Objects.checkIndex(offset, decoded.length() + 1)];
    }
}
