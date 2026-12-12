package com.intellij.util.io;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.io.UTFDataFormatException;
import java.nio.charset.StandardCharsets;

public final class IOUtil {
    private static final String LONG_VALUE = "LONGER_THAN_64K";
    private static final int MAX_CHARS = 1024 * 1024;
    private IOUtil() {}

    public static void writeUTF(DataOutput output, CharSequence text) throws IOException {
        writeUTF(output, text.toString());
    }

    public static void writeUTF(DataOutput output, String text) throws IOException {
        if (text.length() > MAX_CHARS) throw new IOException("String exceeds the plugin data limit");
        if (text.length() < 255 && text.chars().allMatch(c -> c < 128)) {
            output.writeByte(text.length());
            output.writeBytes(text);
            return;
        }
        output.writeByte(255);
        try {
            output.writeUTF(text);
        } catch (UTFDataFormatException tooLong) {
            output.writeUTF(LONG_VALUE);
            output.writeInt(text.length());
            output.writeChars(text);
        }
    }

    public static String readUTF(DataInput input) throws IOException {
        int length = input.readUnsignedByte();
        if (length != 255) {
            byte[] ascii = new byte[length];
            input.readFully(ascii);
            return new String(ascii, StandardCharsets.ISO_8859_1);
        }
        String text = input.readUTF();
        if (!LONG_VALUE.equals(text)) return text;
        int count = input.readInt();
        if (count < 0 || count > MAX_CHARS) throw new IOException("Invalid plugin string length");
        char[] chars = new char[count];
        for (int i = 0; i < count; i++) chars[i] = input.readChar();
        return new String(chars);
    }
}
