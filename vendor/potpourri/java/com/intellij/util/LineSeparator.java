package com.intellij.util;

import java.nio.charset.StandardCharsets;

public enum LineSeparator {
    LF("\n"), CRLF("\r\n"), CR("\r");

    private final String separator;
    LineSeparator(String separator) { this.separator = separator; }

    public String getSeparatorString() { return separator; }
    public byte[] getSeparatorBytes() { return separator.getBytes(StandardCharsets.US_ASCII); }
    public static LineSeparator fromString(String value) {
        for (var option : values()) if (option.separator.equals(value)) return option;
        return getSystemLineSeparator();
    }

    public static LineSeparator getSystemLineSeparator() {
        return switch (System.lineSeparator()) {
            case "\r" -> CR;
            case "\r\n" -> CRLF;
            default -> LF;
        };
    }
}
