package com.intellij.util.io;

import java.io.IOException;
import java.io.Reader;
import java.util.Objects;

public final class IoKt {
    private IoKt() {}

    /** Read at most length characters and close the reader, including on failure. */
    public static CharSequence readCharSequence(Reader reader, int length) throws IOException {
        Objects.requireNonNull(reader);
        try (reader) {
            if (length < 0) throw new NegativeArraySizeException(Integer.toString(length));
            if (length == 0) return "";
            char[] buffer = new char[Math.min(length, 8192)];
            var text = new StringBuilder(buffer.length);
            while (text.length() < length) {
                int count = reader.read(buffer, 0, Math.min(buffer.length, length - text.length()));
                if (count <= 0) break;
                text.append(buffer, 0, count);
            }
            return text.toString();
        }
    }
}
