package com.intellij.openapi.vfs;

/** Detects a UTF-8 byte order mark at the beginning of a file. */
public final class CharsetToolkit {
    private CharsetToolkit() {}

    public static boolean hasUTF8Bom(byte[] bytes) {
        if (bytes == null) throw new IllegalArgumentException("Expected file bytes");
        return bytes.length >= 3 && bytes[0] == (byte) 0xef
                && bytes[1] == (byte) 0xbb && bytes[2] == (byte) 0xbf;
    }
}
